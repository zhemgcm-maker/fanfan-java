package org.example.fanfan.service.impl;

import java.util.UUID;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.mapper.UserMapper;
import org.example.fanfan.pojo.LoginRequest;
import org.example.fanfan.pojo.LoginResponse;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.pojo.UserAccount;
import org.example.fanfan.service.AuthService;
import org.example.fanfan.util.Jwts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final Jwts jwts;

    public AuthServiceImpl(
            UserMapper userMapper,
            BCryptPasswordEncoder passwordEncoder,
            Jwts jwts
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwts = jwts;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse register(LoginRequest request) {
        String username = normalizeUsername(request);
        String password = request.getPassword();
        if (password == null || password.length() < 4) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "密码至少 4 位");
        }

        if (userMapper.findByUsername(username) != null) {
            throw new ApiException(HttpStatus.CONFLICT, "该用户名已被注册");
        }

        String id = UUID.randomUUID().toString();
        String passwordHash = passwordEncoder.encode(password);
        try {
            userMapper.insertUser(id, username, passwordHash, System.currentTimeMillis());
        } catch (DuplicateKeyException exception) {
            throw new ApiException(HttpStatus.CONFLICT, "该用户名已被注册");
        }

        LoginUser user = new LoginUser(id, username);
        return new LoginResponse(jwts.issueToken(user), user);
    }

    @Override
    public LoginResponse login(LoginRequest request) {
        String username = normalizeUsername(request);
        String password = request.getPassword();
        UserAccount account = userMapper.findByUsername(username);

        if (account == null
                || password == null
                || !passwordEncoder.matches(password, account.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        }

        LoginUser user = new LoginUser(account.getId(), account.getUsername());
        return new LoginResponse(jwts.issueToken(user), user);
    }

    private String normalizeUsername(LoginRequest request) {
        if (request == null || request.getUsername() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "用户名需 2-20 个字符");
        }
        String username = request.getUsername().trim();
        if (username.length() < 2 || username.length() > 20) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "用户名需 2-20 个字符");
        }
        return username;
    }
}
