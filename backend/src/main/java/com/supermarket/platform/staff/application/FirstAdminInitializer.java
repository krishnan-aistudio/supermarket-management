package com.supermarket.platform.staff.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.RoleRepository;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Creates the first administrator from configuration. Does nothing once any administrator exists. */
@Component
class FirstAdminInitializer implements ApplicationRunner {

    @ConfigurationProperties("app.first-admin")
    record Settings(String phone, String name) {
    }

    private static final Logger log = LoggerFactory.getLogger(FirstAdminInitializer.class);

    private final Settings settings;
    private final UserRepository users;
    private final RoleRepository roles;
    private final PhoneNumbers phoneNumbers;
    private final AuditService audit;

    FirstAdminInitializer(Settings settings, UserRepository users, RoleRepository roles, PhoneNumbers phoneNumbers,
                          AuditService audit) {
        this.settings = settings;
        this.users = users;
        this.roles = roles;
        this.phoneNumbers = phoneNumbers;
        this.audit = audit;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByRolesCode(Role.ADMIN)) {
            return;
        }
        if (!StringUtils.hasText(settings.phone())) {
            log.warn("There is no administrator yet. Set FIRST_ADMIN_PHONE and restart to create one.");
            return;
        }
        String phone = phoneNumbers.normalize(settings.phone());
        User admin = users.findWithRolesByPhone(phone).orElseGet(() -> new User(phone, settings.name()));
        admin.replaceStaffRoles(roles.findByCodeIn(List.of(Role.ADMIN)));
        users.save(admin);
        audit.userSuccess(admin.getId(), "FIRST_ADMIN_CREATED");
        log.info("Created the first administrator. They set a password with the 'forgot password' flow.");
    }
}
