package com.fail.app.domain.auth.service;

import com.fail.app.common.exception.ApiException;
import com.fail.app.common.exception.ErrorCode;

final class RefreshTokenRevocationException extends ApiException {

    RefreshTokenRevocationException(ErrorCode errorCode) {
        super(errorCode);
    }
}
