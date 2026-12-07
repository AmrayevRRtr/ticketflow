package com.ticketflow.identity.application;

import com.ticketflow.common.error.TicketFlowException;
import org.springframework.http.HttpStatus;

public final class IdentityFailure extends TicketFlowException {

    IdentityFailure(HttpStatus status, String code, String detail) {
        super(status, code, detail);
    }

    public static IdentityFailure invalidLogin() {
        return new IdentityFailure(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect");
    }

    public static IdentityFailure locked() {
        return new IdentityFailure(HttpStatus.LOCKED, "ACCOUNT_LOCKED", "The account is temporarily locked");
    }
}
