package com.atc.springbootpasswordreset.exception;


public class InvalidResetTokenException extends RuntimeException {

	public InvalidResetTokenException() {
		super("The link is invalid or has expired.");
	}
}
