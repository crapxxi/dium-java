package com.dium.demo.admin;

import com.dium.demo.dto.requests.OrderItemRequest;
import com.dium.demo.dto.requests.OrderRequest;
import com.dium.demo.dto.requests.ProductRequest;
import com.dium.demo.dto.requests.VenueRequest;
import com.dium.demo.dto.responses.ProductResponse;
import com.dium.demo.dto.responses.VenueResponse;
import com.dium.demo.enums.FulfillmentType;
import com.dium.demo.enums.OrderStatus;
import com.dium.demo.enums.PaymentMethod;
import com.dium.demo.enums.ProductCategory;
import com.dium.demo.enums.UserRole;
import com.dium.demo.exceptions.AccessDeniedException;
import com.dium.demo.exceptions.BusinessLogicException;
import com.dium.demo.models.User;
import com.dium.demo.repositories.DeliveryIssueRepository;
import com.dium.demo.repositories.DeliveryRepository;
import com.dium.demo.repositories.OrderRepository;
import com.dium.demo.repositories.ProductRepository;
import com.dium.demo.repositories.VenueRepository;
import com.dium.demo.services.admin.AdminManagementService;
import com.dium.demo.services.auth.JwtService;
import com.dium.demo.services.delivery.CourierDeliveryService;
import com.dium.demo.services.delivery.CustomerDeliveryService;
import com.dium.demo.services.delivery.VenueDeliveryService;
import com.dium.demo.services.order.OrderService;
import com.dium.demo.services.product.ProductService;
import com.dium.demo.services.venue.VenueService;
import com.dium.demo.services.wallet.WalletService;
import com.dium.demo.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.TestSecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Администратор управляет любым заведением и удаляет заведения и пользователей. */
class AdminManagementIntegrationTest extends AbstractIntegrationTest {
    private static final String ADDRESS = "Dorm 5, room 12";

    @Autowired
    private AdminManagementService adminService;
    @Autowired
    private VenueService venueService;
    @Autowired
    private ProductService productService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private CourierDeliveryService courierService;
    @Autowired
    private CustomerDeliveryService customerService;
    @Autowired
    private VenueDeliveryService venueDeliveryService;
    @Autowired
    private WalletService walletService;
    @Autowired
    private DeliveryRepository deliveryRepository;
    @Autowired
    private DeliveryIssueRepository issueRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private VenueRepository venueRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JwtService jwtService;

    private User owner;
    private User customer;
    private User courier;
    private User admin;
    private VenueResponse venue;
    private ProductResponse product;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("77050000001", UserRole.VENUE_OWNER);
        customer = createUser("77050000002", UserRole.CLIENT);
        courier = createUser("77050000003", UserRole.CLIENT);
        admin = createUser("77050000009", UserRole.ADMIN);

        authenticate(owner);
        venue = venueService.createVenue(
                new VenueRequest("Cafe", "Test cafe", "Main st. 1", null, true, BigDecimal.ZERO), null);
        product = productService.addProduct(
                new ProductRequest("Burger", BigDecimal.valueOf(1000), null, "Tasty", true, ProductCategory.FOOD, false),
                null);
        productService.toggleStock(product.id());
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
        issueRepository.deleteAll();
        deliveryRepository.deleteAll();
        orderRepository.deleteAll();
        productRepository.deleteAll();
        venueRepository.deleteAll();
    }

    @Test
    void adminManagesAnyVenueLikeItsOwner() throws Exception {
        Long orderId = placeOrder(null);

        authenticate(admin);
        orderService.updateStatus(orderId);
        productService.toggleStock(product.id());
        productService.deleteProduct(product.id());

        assertThat(orderRepository.findByIdOrThrow(orderId).getStatus()).isEqualTo(OrderStatus.PREPARING);
        assertThat(productRepository.findByIdOrThrow(product.id()).getDeleted()).isTrue();

        // Через HTTP тоже: админ удаляет товар чужого заведения
        authenticate(owner);
        ProductResponse other = productService.addProduct(
                new ProductRequest("Tea", BigDecimal.valueOf(300), null, "Hot", true, ProductCategory.DRINK, false),
                null);
        TestSecurityContextHolder.clearContext();
        mockMvc.perform(delete("/api/v1/products/" + other.id()).header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        assertThat(productRepository.findByIdOrThrow(other.id()).getDeleted()).isTrue();
    }

    @Test
    void adminEditsVenueAndAddsProductsByVenueId() throws Exception {
        authenticate(admin);
        venueService.updateVenue(venue.id(),
                new VenueRequest("Cafe 2", "Renamed", "Main st. 2", null, false, BigDecimal.ZERO), null);
        venueService.toggleWork(venue.id());
        ProductResponse added = productService.addProduct(venue.id(),
                new ProductRequest("Soup", BigDecimal.valueOf(500), null, "Hot", true, ProductCategory.FOOD, false),
                null);

        assertThat(venueRepository.findByIdOrThrow(venue.id()).getName()).isEqualTo("Cafe 2");
        assertThat(venueRepository.findByIdOrThrow(venue.id()).getIsWorking()).isFalse();
        assertThat(productRepository.findByIdOrThrow(added.id()).getVenue().getId()).isEqualTo(venue.id());

        // Без id админ не знает, какое заведение менять
        assertThatThrownBy(() -> venueService.toggleWork(null)).isInstanceOf(BusinessLogicException.class);

        // Владелец не может подставить чужой id
        User otherOwner = createUser("77050000004", UserRole.VENUE_OWNER);
        authenticate(otherOwner);
        venueService.createVenue(new VenueRequest("Other", "Other", "x", null, false, BigDecimal.ZERO), null);
        assertThatThrownBy(() -> venueService.toggleWork(venue.id())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void venueWithActiveOrdersCannotBeDeletedThenGoesWithItsHistory() {
        Long orderId = placeOrder(null);

        authenticate(admin);
        assertThatThrownBy(() -> adminService.deleteVenue(venue.id()))
                .isInstanceOf(BusinessLogicException.class)
                .hasMessageContaining("незавершённые");

        finish(orderId);
        authenticate(admin);
        adminService.deleteVenue(venue.id());

        assertThat(venueRepository.findById(venue.id())).isEmpty();
        assertThat(productRepository.findById(product.id())).isEmpty();
        assertThat(orderRepository.findById(orderId)).isEmpty();
        assertThat(userRepository.findById(owner.getId())).as("владелец остаётся").isPresent();
    }

    @Test
    void deletingCourierAndCustomerRemovesTheirHistoryAndWallet() {
        Long orderId = placeOrder(ADDRESS);
        Long deliveryId = delivered(orderId);
        finish(orderId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT balance FROM wallets WHERE user_id = ?", Long.class, courier.getId())).isEqualTo(100);

        authenticate(admin);
        adminService.deleteUser(courier.getId());
        assertThat(userRepository.findById(courier.getId())).isEmpty();
        assertThat(deliveryRepository.findById(deliveryId)).isEmpty();
        assertThat(orderRepository.findById(orderId)).as("заказ клиента остаётся").isPresent();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM wallet_transactions WHERE user_id = ?", Long.class, courier.getId())).isZero();

        adminService.deleteUser(customer.getId());
        assertThat(userRepository.findById(customer.getId())).isEmpty();
        assertThat(orderRepository.findById(orderId)).isEmpty();
    }

    @Test
    void deletingOwnerRemovesTheVenue() {
        authenticate(admin);
        adminService.deleteUser(owner.getId());
        assertThat(userRepository.findById(owner.getId())).isEmpty();
        assertThat(venueRepository.findById(venue.id())).isEmpty();
    }

    @Test
    void busyUsersAdminsAndSelfAreProtected() {
        Long orderId = placeOrder(ADDRESS);
        authenticate(owner);
        orderService.updateStatus(orderId);
        Long deliveryId = deliveryRepository.findByOrderId(orderId).orElseThrow().getId();
        authenticate(courier);
        courierService.accept(deliveryId);

        authenticate(admin);
        assertThatThrownBy(() -> adminService.deleteUser(customer.getId()))
                .isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> adminService.deleteUser(courier.getId()))
                .isInstanceOf(BusinessLogicException.class)
                .hasMessageContaining("везёт");
        assertThatThrownBy(() -> adminService.deleteUser(owner.getId()))
                .isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> adminService.deleteUser(admin.getId()))
                .isInstanceOf(BusinessLogicException.class)
                .hasMessageContaining("самого себя");
        User admin2 = createUser("77050000008", UserRole.ADMIN);
        assertThatThrownBy(() -> adminService.deleteUser(admin2.getId()))
                .isInstanceOf(BusinessLogicException.class);

        authenticate(owner);
        assertThatThrownBy(() -> adminService.deleteVenue(venue.id()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void adminApi() throws Exception {
        TestSecurityContextHolder.clearContext();
        mockMvc.perform(get("/api/v1/admin/users").param("query", "Test VENUE")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].phone").value(owner.getPhone()))
                .andExpect(jsonPath("$[0].venueName").value("Cafe"));

        TestSecurityContextHolder.clearContext();
        mockMvc.perform(delete("/api/v1/admin/users/" + customer.getId()).header("Authorization", bearer(customer)))
                .andExpect(status().isForbidden());

        TestSecurityContextHolder.clearContext();
        mockMvc.perform(delete("/api/v1/admin/venues/" + venue.id()).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(venueRepository.findById(venue.id())).isEmpty();
    }

    // ---------------------------------------------------------------- помощники

    private Long placeOrder(String address) {
        authenticate(customer);
        return orderService.createOrder(new OrderRequest(
                venue.id(),
                List.of(new OrderItemRequest(product.id(), 1, List.of())),
                address,
                null,
                null,
                "Aidar A.",
                address == null ? FulfillmentType.PICKUP : FulfillmentType.DELIVERY,
                PaymentMethod.KASPI)).id();
    }

    private Long delivered(Long orderId) {
        authenticate(owner);
        orderService.updateStatus(orderId); // PREPARING
        Long deliveryId = deliveryRepository.findByOrderId(orderId).orElseThrow().getId();
        authenticate(courier);
        String pickupCode = courierService.accept(deliveryId).pickupCode();
        authenticate(owner);
        orderService.updateStatus(orderId); // READY
        venueDeliveryService.confirmPickup(deliveryId, pickupCode);
        authenticate(customer);
        String code = customerService.getMyOrderDeliveries().get(0).deliveryCode();
        authenticate(courier);
        courierService.confirmDelivered(deliveryId, code);
        return deliveryId;
    }

    /** Доводит заказ до COMPLETED. */
    private void finish(Long orderId) {
        authenticate(owner);
        while (orderRepository.findByIdOrThrow(orderId).getStatus() != OrderStatus.COMPLETED) {
            orderService.updateStatus(orderId);
        }
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private static void authenticate(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }
}
