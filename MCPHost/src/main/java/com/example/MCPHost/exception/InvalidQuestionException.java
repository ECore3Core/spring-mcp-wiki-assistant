package com.example.MCPHost.exception;

public class InvalidQuestionException extends RuntimeException {

    public InvalidQuestionException() {
        super("Question is required");
    }
}
