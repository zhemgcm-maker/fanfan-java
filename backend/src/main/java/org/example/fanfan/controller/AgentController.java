package org.example.fanfan.controller;

import java.util.Map;

import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AgentRunService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentRunService agentRunService;

    public AgentController(AgentRunService agentRunService) {
        this.agentRunService = agentRunService;
    }

    @PostMapping("/run")
    public Map<String, Object> run(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user,
            @RequestBody AgentRequest request
    ) {
        return agentRunService.run(user, request);
    }
}
