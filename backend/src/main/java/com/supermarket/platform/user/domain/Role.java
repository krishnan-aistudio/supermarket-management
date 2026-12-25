package com.supermarket.platform.user.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "roles")
public class Role {

    public static final String CUSTOMER = "CUSTOMER";
    public static final String ADMIN = "ADMIN";
    public static final String DELIVERY_PARTNER = "DELIVERY_PARTNER";

    @Id
    private Short id;
    private String code;
    private String name;
    private String description;
    private boolean otpLoginAllowed;
    private boolean secondFactorRequired;

    @ManyToMany
    @JoinTable(name = "role_permissions",
            joinColumns = @JoinColumn(name = "role_id"), inverseJoinColumns = @JoinColumn(name = "permission_id"))
    private Set<Permission> permissions = new HashSet<>();

    protected Role() {
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isOtpLoginAllowed() {
        return otpLoginAllowed;
    }

    public boolean isSecondFactorRequired() {
        return secondFactorRequired;
    }

    public Set<Permission> getPermissions() {
        return permissions;
    }

    public boolean isStaff() {
        return !CUSTOMER.equals(code);
    }
}
