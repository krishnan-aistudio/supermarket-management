package com.supermarket.platform.staff.api;

import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.staff.application.StaffService;
import com.supermarket.platform.user.domain.Permission;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: staff")
@RestController
@RequestMapping("/api/v1/admin")
class StaffController {

    record CreateStaffRequest(@NotBlank @Size(max = 20) String phone, @NotBlank @Size(max = 120) String fullName,
                              @NotEmpty @Size(max = 10) Set<@NotBlank String> roles) {
    }

    record UpdateStaffRequest(
            @Size(max = 120) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String fullName,
            @Size(max = 20) String phone) {
    }

    record RolesRequest(@NotEmpty @Size(max = 10) Set<@NotBlank String> roles) {
    }

    record StaffResponse(UUID id, String phone, @Nullable String fullName, @Nullable String email, User.Status status, Set<String> roles,
                         boolean passwordSet, @Nullable Instant lastLoginAt, Instant createdAt) {
        static StaffResponse of(User user) {
            return new StaffResponse(user.getId(), user.getPhone(), user.getFullName(), user.getEmail(), user.getStatus(),
                    user.roleCodes(), user.getPasswordHash() != null, user.getLastLoginAt(), user.getCreatedAt());
        }
    }

    record RoleResponse(String code, String name, String description, List<String> permissions) {
        static RoleResponse of(Role role) {
            return new RoleResponse(role.getCode(), role.getName(), role.getDescription(),
                    role.getPermissions().stream().map(Permission::getCode).sorted().toList());
        }
    }

    private final StaffService staff;

    StaffController(StaffService staff) {
        this.staff = staff;
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('staff:view')")
    List<RoleResponse> roles() {
        return staff.staffRoles().stream().map(RoleResponse::of).toList();
    }

    @Operation(summary = "List staff", description = "Newest first. `search` matches part of a name or phone number.")
    @GetMapping("/staff")
    @PreAuthorize("hasAuthority('staff:view')")
    PageResponse<StaffResponse> list(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) User.Status status,
            @RequestParam(required = false) String search,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("createdAt").descending().and(Sort.by("id")));
        return PageResponse.of(staff.search(role, status, search, newestFirst), StaffResponse::of);
    }

    @GetMapping("/staff/{id}")
    @PreAuthorize("hasAuthority('staff:view')")
    StaffResponse get(@PathVariable UUID id) {
        return StaffResponse.of(staff.get(id));
    }

    @Operation(summary = "Add a staff member", description = "They set their own password with the 'forgot password' flow.")
    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('staff:manage')")
    StaffResponse create(@Valid @RequestBody CreateStaffRequest request) {
        return StaffResponse.of(staff.create(request.phone(), request.fullName().trim(), request.roles()));
    }

    @PatchMapping("/staff/{id}")
    @PreAuthorize("hasAuthority('staff:manage')")
    StaffResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateStaffRequest request) {
        return StaffResponse.of(staff.update(id, request.fullName(), request.phone()));
    }

    @Operation(summary = "Replace a staff member's roles", description = "Signs them out, so the change applies at once.")
    @PutMapping("/staff/{id}/roles")
    @PreAuthorize("hasAuthority('staff:manage')")
    StaffResponse changeRoles(@PathVariable UUID id, @Valid @RequestBody RolesRequest request) {
        return StaffResponse.of(staff.changeRoles(id, request.roles()));
    }

    @PostMapping("/staff/{id}/activate")
    @PreAuthorize("hasAuthority('staff:manage')")
    StaffResponse activate(@PathVariable UUID id) {
        return StaffResponse.of(staff.setActive(id, true));
    }

    @Operation(summary = "Deactivate a staff member", description = "Signs them out at once.")
    @PostMapping("/staff/{id}/deactivate")
    @PreAuthorize("hasAuthority('staff:manage')")
    StaffResponse deactivate(@PathVariable UUID id) {
        return StaffResponse.of(staff.setActive(id, false));
    }
}
