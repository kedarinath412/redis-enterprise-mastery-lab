package com.kedar.redisenterprise.redisinfrastructure.demo;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/redis/demo")
public class RedisDemoController {

    private final RedisDemoService redisDemoService;

    public RedisDemoController(RedisDemoService redisDemoService) {
        this.redisDemoService = redisDemoService;
    }

    @GetMapping
    public RedisDemoResponse getDemo() {
        return redisDemoService.read();
    }

    @PostMapping
    public RedisDemoResponse initializeDemo() {
        return redisDemoService.initialize();
    }
}
