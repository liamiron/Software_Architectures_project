package com.artauction.bidding.api;

import java.util.stream.Collectors;

import com.artauction.bidding.domain.AuctionAlreadyExistsException;
import com.artauction.bidding.domain.AuctionNotFoundException;
import com.artauction.bidding.domain.AuctionNotOpenException;
import com.artauction.bidding.domain.BidTooLowException;
import com.artauction.bidding.domain.BiddingException;
import com.artauction.bidding.domain.InvalidBidException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(AuctionNotFoundException.class)
    public ProblemDetail handleNotFound(AuctionNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler({AuctionAlreadyExistsException.class, AuctionNotOpenException.class, BidTooLowException.class})
    public ProblemDetail handleConflict(BiddingException ex) {
        return problem(HttpStatus.CONFLICT, ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(InvalidBidException.class)
    public ProblemDetail handleInvalidBid(InvalidBidException ex) {
        return problem(HttpStatus.BAD_REQUEST, ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", details);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(code);
        pd.setProperty("code", code);
        return pd;
    }
}
