package com.supermarket.platform.user.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {

    @EntityGraph(attributePaths = "roles.permissions")
    Optional<User> findWithRolesById(UUID id);

    @EntityGraph(attributePaths = "roles.permissions")
    Optional<User> findWithRolesByPhone(String phone);

    @EntityGraph(attributePaths = "roles.permissions")
    Optional<User> findWithRolesByEmailAndEmailVerifiedAtIsNotNull(String email);

    boolean existsByEmailAndEmailVerifiedAtIsNotNull(String email);

    boolean existsByPhone(String phone);

    boolean existsByRolesCode(String roleCode);

    /** {@code namePattern} is a lower-case LIKE pattern with '\' as its escape character. */
    @Query("""
            select u from User u
            where exists (select 1 from u.roles r where r.code <> 'CUSTOMER' and (:role is null or r.code = :role))
              and (:status is null or u.status = :status)
              and (:namePattern is null or lower(u.fullName) like :namePattern escape '\\' or u.phone like :namePattern escape '\\')
            """)
    Page<User> searchStaff(String role, User.Status status, String namePattern, Pageable pageable);
}
