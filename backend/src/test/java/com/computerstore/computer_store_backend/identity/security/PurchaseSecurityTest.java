package com.computerstore.computer_store_backend.identity.security;

import com.computerstore.computer_store_backend.identity.authorization.*;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.identity.security.*;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.partners.repository.SupplierRepository;
import com.computerstore.computer_store_backend.partners.service.SupplierService;
import com.computerstore.computer_store_backend.purchasing.controller.PurchaseController;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseItemRepository;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseRepository;
import com.computerstore.computer_store_backend.purchasing.service.PurchaseService;
import com.computerstore.computer_store_backend.shared.error.GlobalExceptionHandler;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(PurchaseSecurityTest.Fixture.class)
@WebAppConfiguration
class PurchaseSecurityTest {
    private static final String BASE = "/api/v1/purchases";
    private static final String CREATE = "{\"supplierId\":\"7\",\"notes\":\"test\"}";
    private static final String ITEM = "{\"productId\":\"9\",\"quantity\":\"2\",\"unitCost\":\"1200\"}";
    private static final List<String> ALL = List.of("PURCHASE_READ", "PURCHASE_CREATE", "PURCHASE_UPDATE",
            "PURCHASE_CONFIRM", "PURCHASE_CANCEL");

    @Autowired WebApplicationContext context;
    @Autowired AppUserRepository users;
    @Autowired EntityManager entities;
    @Autowired PurchaseRepository purchases;
    @Autowired PurchaseItemRepository items;
    private TypedQuery<String> roles;
    private TypedQuery<String> grants;
    private EmployeePrincipal principal;
    private MockMvc mvc;

    @BeforeEach @SuppressWarnings("unchecked")
    void setup() {
        reset(users, entities, purchases, items);
        roles = mock(TypedQuery.class, RETURNS_SELF);
        grants = mock(TypedQuery.class, RETURNS_SELF);
        when(entities.createQuery(contains("select distinct r.code"), eq(String.class))).thenReturn(roles);
        when(entities.createQuery(contains("select distinct p.code"), eq(String.class))).thenReturn(grants);
        var employee = mock(AppUser.class);
        when(employee.getId()).thenReturn(42L);
        when(employee.getUsername()).thenReturn("purchase-tester");
        when(employee.getPasswordHash()).thenReturn("test-only");
        when(employee.getActive()).thenReturn(true);
        when(users.findByUsername("purchase-tester")).thenReturn(Optional.of(employee));
        when(users.findById(42L)).thenReturn(Optional.of(employee));
        principal = new EmployeeUserDetailsService(users).loadUserByUsername("purchase-tester")
                .forSession(java.time.Instant.now());
        clearInvocations(users);
        when(purchases.search(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private List<MockHttpServletRequestBuilder> requests() {
        return List.of(
                get(BASE), get(BASE + "/1"),
                post(BASE).contentType(MediaType.APPLICATION_JSON).content(CREATE),
                put(BASE + "/1").contentType(MediaType.APPLICATION_JSON).content(CREATE),
                post(BASE + "/1/items").contentType(MediaType.APPLICATION_JSON).content(ITEM),
                put(BASE + "/1/items/2").contentType(MediaType.APPLICATION_JSON).content(ITEM),
                delete(BASE + "/1/items/2"), post(BASE + "/1/confirm"),
                post(BASE + "/1/cancel").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"test\"}"));
    }

    @Test void anonymousCannotReadOrMutatePurchases() throws Exception {
        for (var request : requests()) mvc.perform(request.with(csrf())).andExpect(status().isUnauthorized());
        verifyNoInteractions(purchases, items);
    }

    @Test void eachPurchasePermissionIsRequiredAtItsServiceBoundary() throws Exception {
        when(roles.getResultList()).thenReturn(List.of("MANAGER"));
        for (int permissionIndex = 0; permissionIndex < ALL.size(); permissionIndex++) {
            String missing = ALL.get(permissionIndex);
            when(grants.getResultList()).thenReturn(ALL.stream().filter(code -> !code.equals(missing)).toList());
            List<Integer> indexes = switch (missing) {
                case "PURCHASE_READ" -> List.of(0, 1);
                case "PURCHASE_CREATE" -> List.of(2);
                case "PURCHASE_UPDATE" -> List.of(3, 4, 5, 6);
                case "PURCHASE_CONFIRM" -> List.of(7);
                default -> List.of(8);
            };
            for (int index : indexes) mvc.perform(requests().get(index).with(user(principal)).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(purchases, items);
    }

    @Test void everyMutationRejectsMissingOrInvalidCsrfBeforeService() throws Exception {
        when(roles.getResultList()).thenReturn(List.of("MANAGER"));
        when(grants.getResultList()).thenReturn(ALL);
        for (var request : requests().subList(2, 9)) {
            mvc.perform(request.with(user(principal))).andExpect(status().isForbidden());
            mvc.perform(request.with(user(principal)).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
        }
        verifyNoInteractions(purchases, items);
    }

    @Configuration(proxyBeanMethods = false) @EnableWebMvc @EnableWebSecurity
    @Import({SecurityConfig.class, ApiAuthenticationEntryPoint.class, ApiAccessDeniedHandler.class,
            EmployeeUserDetailsService.class, PurchaseController.class, PurchaseService.class,
            GlobalExceptionHandler.class, CurrentActorService.class, RoleResolutionService.class,
            AuthorizationService.class, PermissionPolicy.class})
    static class Fixture {
        @Bean AppUserRepository users() { return mock(AppUserRepository.class); }
        @Bean PurchaseRepository purchases() { return mock(PurchaseRepository.class); }
        @Bean PurchaseItemRepository items() { return mock(PurchaseItemRepository.class); }
        @Bean SupplierRepository suppliers() { return mock(SupplierRepository.class); }
        @Bean SupplierService supplierGuard() { return mock(SupplierService.class); }
        @Bean ProductRepository products() { return mock(ProductRepository.class); }
        @Bean InventoryRepository inventories() { return mock(InventoryRepository.class); }
        @Bean InventoryOperationsService inventoryOperations() { return mock(InventoryOperationsService.class); }
        @Bean EntityManager entities() { return mock(EntityManager.class); }
        @Bean UtcTimeProvider time() { return new UtcTimeProvider(Clock.systemUTC()); }
    }
}
