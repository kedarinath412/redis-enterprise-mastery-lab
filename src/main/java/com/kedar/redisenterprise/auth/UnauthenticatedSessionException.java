package com.kedar.redisenterprise.auth;

public class UnauthenticatedSessionException extends RuntimeException {

    public UnauthenticatedSessionException() {
        super("No authenticated session exists.");
    }
}
