package com.example.lms.controller;

import com.example.lms.config.AuthPrincipal;
import com.example.lms.dto.ApiResponse;
import com.example.lms.dto.DiscussionDto.*;
import com.example.lms.service.DiscussionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController @RequestMapping("/api/discussions") @RequiredArgsConstructor
public class DiscussionController {
    private final DiscussionService service;

    @GetMapping
    public ApiResponse<ListResponse> list(@AuthenticationPrincipal AuthPrincipal p) {
        return ApiResponse.success("Discussions fetched.", service.list(p.getId()));
    }

    @PostMapping
    public ApiResponse<Item> create(@AuthenticationPrincipal AuthPrincipal p, @Valid @RequestBody Request body) {
        return ApiResponse.success("Discussion created successfully", service.save(p.getId(), null, body));
    }

    @PutMapping("/{id}")
    public ApiResponse<Item> update(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id,
                                    @Valid @RequestBody Request body) {
        return ApiResponse.success("Discussion updated successfully", service.save(p.getId(), id, body));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id) {
        service.delete(p.getId(), id);
        return ApiResponse.success("Discussion deleted successfully");
    }

    @GetMapping("/{id}/messages")
    public ApiResponse<List<Message>> messages(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id) {
        return ApiResponse.success("Messages fetched.", service.messages(p.getId(), id));
    }

    @PostMapping("/{id}/messages")
    public ApiResponse<Message> send(@AuthenticationPrincipal AuthPrincipal p, @PathVariable Long id,
                                     @Valid @RequestBody MessageRequest body) {
        return ApiResponse.success("Message sent.", service.send(p.getId(), id, body));
    }
}
