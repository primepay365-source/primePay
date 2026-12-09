package com.primepay.model;

import java.util.Set;

public enum AccountRole {
    ADMIN,
    SUPER_DISTRIBUTOR,
    MASTER_DISTRIBUTOR,
    DISTRIBUTOR,
    RETAILER;

    public boolean canTransact() {
        return this != ADMIN;
    }

    /**
     * Levels an account of this role may sit under. Any role may be created directly under any level above it
     * (never below or at its own level), so all supported hierarchy flows are allowed — e.g. a Distributor under
     * Admin, Super or Master Distributor; a Retailer under any of Admin/Super/Master/Distributor. The commission
     * chain for an account then has only the levels that are actually present above it (vacant levels roll up).
     */
    public Set<AccountRole> allowedParentRoles() {
        return switch (this) {
            case ADMIN -> Set.of();
            case SUPER_DISTRIBUTOR -> Set.of(ADMIN);
            case MASTER_DISTRIBUTOR -> Set.of(ADMIN, SUPER_DISTRIBUTOR);
            case DISTRIBUTOR -> Set.of(ADMIN, SUPER_DISTRIBUTOR, MASTER_DISTRIBUTOR);
            case RETAILER -> Set.of(ADMIN, SUPER_DISTRIBUTOR, MASTER_DISTRIBUTOR, DISTRIBUTOR);
        };
    }
}
