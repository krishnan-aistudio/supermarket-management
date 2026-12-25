package com.supermarket.platform.demo;

import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.dispatch.application.PartnerService;
import com.supermarket.platform.dispatch.application.PartnerService.Terms;
import com.supermarket.platform.dispatch.application.PartnerService.Vehicle;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.RoleRepository;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Adds someone who delivers to a demo shop, also to one that was made before the platform had deliveries. */
@Component
@Profile("!prod")
@ConditionalOnProperty("app.demo-data")
@Order(2)
class DemoDeliveryLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDeliveryLoader.class);
    /** Sign in to the delivery app with this number. The code appears in the log. */
    private static final String DEMO_PARTNER = "+919876500001";

    private final PartnerService partners;
    private final UserRepository users;
    private final RoleRepository roles;
    private final BusinessDay businessDay;
    private final JdbcClient jdbc;

    DemoDeliveryLoader(PartnerService partners, UserRepository users, RoleRepository roles, BusinessDay businessDay, JdbcClient jdbc) {
        this.partners = partners;
        this.users = users;
        this.roles = roles;
        this.businessDay = businessDay;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        boolean wanted = jdbc.sql("select exists (select 1 from stores) and not exists (select 1 from delivery_partners)").query(Boolean.class).single();
        if (!wanted || users.existsByPhone(DEMO_PARTNER)) {
            return;
        }
        var user = new User(DEMO_PARTNER, "Rahul Das");
        user.replaceStaffRoles(roles.findByCodeIn(List.of(Role.DELIVERY_PARTNER)));
        users.saveAndFlush(user);
        partners.register(user.getId(), new Terms("KL07 20190001234", businessDay.today().plusYears(5), 3, Set.of(),
                new Vehicle(VehicleType.SCOOTER, "KL07AB1234", new BigDecimal(25))));
        // Live tracking needs to know where the demo customer's door is.
        jdbc.sql("""
                update customer_addresses set latitude = 9.981600, longitude = 76.275600
                where recipient_phone = :phone and pincode = '682031' and latitude is null""")
                .param("phone", DemoDataLoader.DEMO_CUSTOMER).update();
        log.info("Sign in to the delivery app as {}", DEMO_PARTNER);
    }
}
