package com.dium.demo.services.admin;

import com.dium.demo.dto.responses.AdminResponses;
import com.dium.demo.enums.OrderStatus;
import com.dium.demo.enums.UserRole;
import com.dium.demo.exceptions.BusinessLogicException;
import com.dium.demo.models.User;
import com.dium.demo.security.access.RequireRole;
import com.dium.demo.services.auth.CustomUserDetailsService;
import com.dium.demo.services.file.FileService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Удаление заведений и пользователей администратором.
 *
 * <p>Удаление настоящее: строки уходят из базы вместе со всем, что от них зависит
 * (меню, заказы, доставки). Журнал баллов других пользователей не трогается — в нём
 * ссылки на заказы без FK. Пока у заведения или пользователя есть незавершённые
 * заказы или доставки, удалять нельзя: иначе пропадут деньги и баллы «в пути».
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminManagementService {
    private static final int ACTIVE_FROM = OrderStatus.PENDING.ordinal();
    private static final int ACTIVE_TO = OrderStatus.READY.ordinal();

    private final JdbcTemplate jdbc;
    private final CustomUserDetailsService userDetailsService;
    private final FileService fileService;

    @RequireRole(UserRole.ADMIN)
    @Transactional(readOnly = true)
    public List<AdminResponses.User> searchUsers(String query) {
        String q = query == null ? "" : query.trim();
        String like = "%" + q.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query("""
                        SELECT u.id, u.name, u.phone, u.role, v.id AS venue_id, v.name AS venue_name
                        FROM users u
                        LEFT JOIN venues v ON v.owner_id = u.id
                        WHERE ? = '' OR lower(u.name) LIKE ? OR u.phone LIKE ?
                        ORDER BY u.id DESC
                        LIMIT 100
                        """,
                (rs, i) -> new AdminResponses.User(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("phone"),
                        UserRole.valueOf(rs.getString("role")),
                        (Long) rs.getObject("venue_id"),
                        rs.getString("venue_name")),
                q, like, like);
    }

    @RequireRole(UserRole.ADMIN)
    @Transactional
    public void deleteVenue(Long venueId) {
        lockVenue(venueId);
        long active = count("SELECT count(*) FROM orders WHERE venue_id = ? AND status BETWEEN ? AND ?",
                venueId, ACTIVE_FROM, ACTIVE_TO);
        if (active > 0) {
            throw new BusinessLogicException("У заведения есть незавершённые заказы (" + active
                    + "). Завершите или отмените их, потом удаляйте");
        }
        List<String> images = venueImages(venueId);
        removeVenue(venueId);
        deleteFilesAfterCommit(images);
        log.info("Admin {} deleted venue {}", userDetailsService.getCurrentUser().getId(), venueId);
    }

    @RequireRole(UserRole.ADMIN)
    @Transactional
    public void deleteUser(Long userId) {
        User admin = userDetailsService.getCurrentUser();
        if (admin.getId().equals(userId)) {
            throw new BusinessLogicException("Нельзя удалить самого себя");
        }
        String role = jdbc.query("SELECT role FROM users WHERE id = ? FOR UPDATE",
                        (rs, i) -> rs.getString(1), userId)
                .stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Пользователь не найден"));
        if (UserRole.ADMIN.name().equals(role)) {
            throw new BusinessLogicException("Администратора удалить нельзя");
        }

        long activeOrders = count("SELECT count(*) FROM orders WHERE user_id = ? AND status BETWEEN ? AND ?",
                userId, ACTIVE_FROM, ACTIVE_TO);
        if (activeOrders > 0) {
            throw new BusinessLogicException("У пользователя есть незавершённые заказы (" + activeOrders + ")");
        }
        long activeDeliveries = count("""
                SELECT count(*) FROM deliveries
                WHERE courier_id = ? AND status IN ('ASSIGNED', 'PICKED_UP')
                """, userId);
        if (activeDeliveries > 0) {
            throw new BusinessLogicException("Пользователь сейчас везёт заказ (" + activeDeliveries
                    + "). Снимите его с доставки, потом удаляйте");
        }

        List<String> images = new ArrayList<>();
        Long venueId = jdbc.query("SELECT id FROM venues WHERE owner_id = ?", (rs, i) -> rs.getLong(1), userId)
                .stream().findFirst().orElse(null);
        if (venueId != null) {
            lockVenue(venueId);
            long venueActive = count("SELECT count(*) FROM orders WHERE venue_id = ? AND status BETWEEN ? AND ?",
                    venueId, ACTIVE_FROM, ACTIVE_TO);
            if (venueActive > 0) {
                throw new BusinessLogicException("У заведения пользователя есть незавершённые заказы ("
                        + venueActive + ")");
            }
            images.addAll(venueImages(venueId));
            removeVenue(venueId);
        }

        // Завершённые доставки, которые он вёз курьером (у чужих заказов), и его собственные заказы
        jdbc.update("DELETE FROM deliveries WHERE courier_id = ?", userId);
        jdbc.update("DELETE FROM orders WHERE user_id = ?", userId);
        // Кошелёк и его журнал удаляются каскадом, проблемы доставок теряют ссылку (SET NULL)
        jdbc.update("DELETE FROM users WHERE id = ?", userId);

        deleteFilesAfterCommit(images);
        log.info("Admin {} deleted user {}", admin.getId(), userId);
    }

    private void lockVenue(Long venueId) {
        jdbc.query("SELECT id FROM venues WHERE id = ? FOR UPDATE", (rs, i) -> rs.getLong(1), venueId)
                .stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Заведение не найдено"));
    }

    private void removeVenue(Long venueId) {
        // order_items ссылаются на товары с RESTRICT, поэтому сначала заказы, потом заведение
        jdbc.update("DELETE FROM orders WHERE venue_id = ?", venueId);
        jdbc.update("DELETE FROM venues WHERE id = ?", venueId);
    }

    private List<String> venueImages(Long venueId) {
        return jdbc.queryForList("""
                SELECT image_url FROM venues WHERE id = ? AND image_url IS NOT NULL
                UNION ALL
                SELECT image_url FROM products WHERE venue_id = ? AND image_url IS NOT NULL
                """, String.class, venueId, venueId);
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    /** Картинки удаляем только когда строки точно ушли из базы. */
    private void deleteFilesAfterCommit(List<String> urls) {
        if (urls.isEmpty()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (String url : urls) {
                    try {
                        fileService.deleteFile(url);
                    } catch (RuntimeException e) {
                        log.warn("Could not delete file {}: {}", url, e.getMessage());
                    }
                }
            }
        });
    }
}
