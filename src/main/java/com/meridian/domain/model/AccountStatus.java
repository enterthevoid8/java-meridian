package com.meridian.domain.model;

/** Lifecycle of an account aggregate. NONE = no AccountOpened event seen yet. */
public enum AccountStatus { NONE, OPEN, CLOSED }
