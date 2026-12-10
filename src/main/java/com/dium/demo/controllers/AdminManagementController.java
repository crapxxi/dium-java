package com.dium.demo.controllers;

import com.dium.demo.dto.responses.AdminResponses;
import com.dium.demo.services.admin.AdminManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Администратор: пользователи и удаление.
 * Товары, модификаторы и заказы любого заведения админ меняет через обычные эндпоинты владельца.
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin management", description = "Пользователи, удаление заведений и пользователей")
@SecurityRequirement(name = "bearerAuth")
public class AdminManagementController {
    private final AdminManagementService service;

    @Operation(summary = "Пользователи", description = "Поиск по имени или телефону, не больше 100 строк")
    @GetMapping("/users")
    public ResponseEntity<List<AdminResponses.User>> users(@RequestParam(required = false) String query) {
        return ResponseEntity.ok(service.searchUsers(query));
    }

    @Operation(summary = "Удалить пользователя",
            description = "Вместе с его заведением, заказами и кошельком. Нельзя, пока есть незавершённые заказы или доставки")
    @DeleteMapping("/users/{userId}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long userId) {
        service.deleteUser(userId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Удалить заведение",
            description = "Вместе с меню и историей заказов. Нельзя, пока есть незавершённые заказы")
    @DeleteMapping("/venues/{venueId}")
    public ResponseEntity<Void> deleteVenue(@PathVariable Long venueId) {
        service.deleteVenue(venueId);
        return ResponseEntity.noContent().build();
    }
}
