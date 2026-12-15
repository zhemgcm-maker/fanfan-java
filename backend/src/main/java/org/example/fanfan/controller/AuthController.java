package org.example.fanfan.controller;

import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.LoginRequest;
import org.example.fanfan.pojo.LoginResponse;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public LoginResponse register(@RequestBody LoginRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public LoginResponse login(@RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public LoginUser me(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user
    ) {
        return user;
    }
}
