package com.supermarket.platform.dispatch.domain;

/** Speeds are averages through a city, stops included. */
public enum VehicleType {
    BICYCLE(12), MOTORCYCLE(22), SCOOTER(22), THREE_WHEELER(18), VAN(18);

    private final double kmPerHour;

    VehicleType(double kmPerHour) {
        this.kmPerHour = kmPerHour;
    }

    public double minutesFor(double km) {
        return km / kmPerHour * 60;
    }
}
