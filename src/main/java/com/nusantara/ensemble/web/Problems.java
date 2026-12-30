package com.nusantara.ensemble.web;

import com.nusantara.ensemble.room.RoomException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Turns problems people can fix into clear answers. Anything else stays a server error. */
@RestControllerAdvice
class Problems {
    @ExceptionHandler({IllegalArgumentException.class, RoomException.class})
    ProblemDetail wrongInput(RuntimeException problem) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, problem.getMessage() == null ? "That can't be used." : problem.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail tooLarge() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "This file is too large. The limit is 512 KB.");
    }
}
