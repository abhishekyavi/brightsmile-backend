package com.brightsmile.backend;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock tests can pin to a fixed instant, e.g. to check that past slots are hidden. */
public class MutableClock extends Clock {

    private volatile Clock delegate = Clock.systemUTC();

    public void fixAt(Instant instant) {
        delegate = Clock.fixed(instant, ZoneOffset.UTC);
    }

    public void reset() {
        delegate = Clock.systemUTC();
    }

    @Override
    public ZoneId getZone() {
        return delegate.getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return delegate.withZone(zone);
    }

    @Override
    public Instant instant() {
        return delegate.instant();
    }
}
