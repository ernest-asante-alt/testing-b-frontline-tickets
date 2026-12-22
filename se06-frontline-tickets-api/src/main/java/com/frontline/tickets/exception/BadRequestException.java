package com.frontline.tickets.exception;

import java.util.Map;

public class BadRequestException extends RuntimeException {
    private final Map<String, String> fields;

    public BadRequestException(String message, Map<String, String> fields) {
        super(message);
        this.fields = fields;
    }

    public Map<String, String> getFields() { return fields; }
}
