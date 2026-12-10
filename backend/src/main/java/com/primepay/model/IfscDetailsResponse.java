package com.primepay.model;

/** Result of an IFSC lookup. verificationMode SIMULATED means no bank or IFSC registry was contacted. */
public record IfscDetailsResponse(String ifsc, String bankName, String branch, String city, String verificationMode) {
}
