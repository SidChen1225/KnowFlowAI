package com.knowflow.user.enums;

/**
 * Account lifecycle. Stored by enum constant name; the database check constraint
 * uses the same values.
 */
public enum UserStatus {
    ACTIVE,
    DISABLED
}
