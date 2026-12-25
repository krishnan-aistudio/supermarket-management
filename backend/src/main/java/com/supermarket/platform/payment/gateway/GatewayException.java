package com.supermarket.platform.payment.gateway;

/** The gateway refused a request, or could not be reached. */
public class GatewayException extends RuntimeException {

    private final boolean refused;

    public GatewayException(String message, boolean refused) {
        super(message);
        this.refused = refused;
    }

    /** True when asking again would get the same answer. */
    public boolean isRefused() {
        return refused;
    }
}
