package com.atc.springbootpasswordreset.controller;

import com.atc.springbootpasswordreset.domain.dto.ForgotPasswordRequest;
import com.atc.springbootpasswordreset.domain.dto.ResetPasswordRequest;
import com.atc.springbootpasswordreset.service.PasswordResetService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/password")
public class ForgotPasswordController {

    private final PasswordResetService passwordResetService;

    public ForgotPasswordController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }



    @PostMapping("/forgot")
    public ResponseEntity<Map<String,String>> forgotPassword(@RequestBody @Valid ForgotPasswordRequest request){
        passwordResetService.requestPasswordReset(request.getEmail());
        return ResponseEntity.ok(Map.of("message",
                "If this email address is registered, a password reset link will be sent."));
    }

    @PostMapping("/reset")
    public ResponseEntity<Map<String,String>> resetPassword(@RequestBody @Valid ResetPasswordRequest request){
        passwordResetService.resetPassword(request.getToken(), request.getNewPassword());
        return ResponseEntity.ok(Map.of("message", "Your password has been updated."));
    }

}
