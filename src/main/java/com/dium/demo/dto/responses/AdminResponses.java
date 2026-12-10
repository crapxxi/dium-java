package com.dium.demo.dto.responses;

import com.dium.demo.enums.UserRole;

/** Ответы админских эндпоинтов управления. */
public final class AdminResponses {
    private AdminResponses() {
    }

    /** Пользователь в списке администратора; venueId и venueName есть только у владельцев. */
    public record User(Long id, String name, String phone, UserRole role, Long venueId, String venueName) {
    }
}
