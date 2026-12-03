package dev.payledger.auth;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Caps expensive password hashing and demo account creation on a single free-tier instance. */
@Component
public class AuthBudget {
    private static final int CAPACITY=60;
    private double available=CAPACITY;
    private long last=System.nanoTime();
    public synchronized void acquire() {
        long now=System.nanoTime();
        available=Math.min(CAPACITY, available+(now-last)/1_000_000_000.0);
        last=now;
        if(available<1) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Too many sign-in attempts. Try again shortly.");
        available--;
    }
}
