package com.dium.demo.services.venue;

import com.dium.demo.enums.UserRole;
import com.dium.demo.exceptions.AccessDeniedException;
import com.dium.demo.exceptions.BusinessLogicException;
import com.dium.demo.models.User;
import com.dium.demo.models.Venue;
import com.dium.demo.repositories.VenueRepository;
import com.dium.demo.services.auth.CustomUserDetailsService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Заведение текущего пользователя — единая точка вместо повторяющегося поиска в сервисах. */
@Component
@RequiredArgsConstructor
public class CurrentVenueProvider {
    private final CustomUserDetailsService userDetailsService;
    private final VenueRepository venueRepository;

    /** @throws EntityNotFoundException если у текущего пользователя ещё нет заведения */
    public Venue getCurrentVenue() {
        User user = userDetailsService.getCurrentUser();
        return venueRepository.findByOwner_Id(user.getId())
                .orElseThrow(() -> new EntityNotFoundException("User doesn't have a venue"));
    }

    /**
     * Заведение, которым управляет текущий пользователь: администратор — любое по {@code venueId},
     * владелец — только своё ({@code venueId} можно не передавать).
     */
    public Venue getManagedVenue(Long venueId) {
        User user = userDetailsService.getCurrentUser();
        if (user.getRole() == UserRole.ADMIN) {
            if (venueId == null) {
                throw new BusinessLogicException("Укажите venueId: администратор управляет заведением по его id");
            }
            return venueRepository.findByIdOrThrow(venueId);
        }
        Venue venue = getCurrentVenue();
        if (venueId != null && !venueId.equals(venue.getId())) {
            throw new AccessDeniedException("Access denied: venue belongs to another owner");
        }
        return venue;
    }
}
