package org.example.fanfan.service;

import org.example.fanfan.pojo.LoginRequest;
import org.example.fanfan.pojo.LoginResponse;

public interface AuthService {

    LoginResponse register(LoginRequest request);

    LoginResponse login(LoginRequest request);
}
