package com.computerstore.computer_store_backend.identity.security;

import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.shared.time.TimeConfig;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.savedrequest.NullRequestCache;

@Configuration(proxyBeanMethods = false)
@Import(TimeConfig.class)
public class SecurityConfig {
    @Value("${csm.revenue-reports.enabled:false}")
    private boolean revenueReports;
    @Value("${csm.inventory-workflows.enabled:false}")
    private boolean inventoryWorkflows;

    // Production cookie deployment remains pending.
    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
            ApiAuthenticationEntryPoint entryPoint, ApiAccessDeniedHandler deniedHandler,
            SecurityContextRepository contexts, CsrfTokenRepository csrfTokens,
            XorCsrfTokenRequestAttributeHandler csrfHandler, AppUserRepository users, Clock clock,
            @Value("${csm.staff-management.enabled:false}") boolean staffManagement,
            @Value("${csm.payment.enabled:false}") boolean payment) throws Exception {
        // Verify the Customer V9 grants before deploying this release.
        return buildApiSecurityFilterChain(http, entryPoint, deniedHandler, contexts, csrfTokens, csrfHandler,
                users, clock, true, staffManagement, payment);
    }

    SecurityFilterChain buildApiSecurityFilterChain(HttpSecurity http,
            ApiAuthenticationEntryPoint entryPoint, ApiAccessDeniedHandler deniedHandler,
            SecurityContextRepository contexts, CsrfTokenRepository csrfTokens,
            XorCsrfTokenRequestAttributeHandler csrfHandler, AppUserRepository users, Clock clock, boolean customerReleased,
            boolean staffManagement) throws Exception {
        return buildApiSecurityFilterChain(http, entryPoint, deniedHandler, contexts, csrfTokens, csrfHandler,
                users, clock, customerReleased, staffManagement, false);
    }

    private SecurityFilterChain buildApiSecurityFilterChain(HttpSecurity http,
            ApiAuthenticationEntryPoint entryPoint, ApiAccessDeniedHandler deniedHandler,
            SecurityContextRepository contexts, CsrfTokenRepository csrfTokens,
            XorCsrfTokenRequestAttributeHandler csrfHandler, AppUserRepository users, Clock clock, boolean customerReleased,
            boolean staffManagement, boolean payment) throws Exception {
        return http
                .addFilterBefore(new SessionVersionFilter(users, entryPoint, clock), CsrfFilter.class)
                .addFilterAfter(new SessionVersionFilter.Activity(clock, entryPoint), AuthorizationFilter.class)
                .authorizeHttpRequests(authorize -> {
                    authorize
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me", "/api/v1/auth/ui-capabilities").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout", "/api/v1/auth/change-password").authenticated()
                        // The service layer checks each operation's permission against current server grants.
                        .requestMatchers(HttpMethod.GET, "/api/v1/categories", "/api/v1/categories/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/categories", "/api/v1/categories/{id}/deactivate", "/api/v1/categories/{id}/reactivate").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/categories/{id}").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/products", "/api/v1/products/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/products", "/api/v1/products/{id}/deactivate", "/api/v1/products/{id}/reactivate").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/products/{id}", "/api/v1/products/{id}/price").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/suppliers", "/api/v1/suppliers/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/suppliers", "/api/v1/suppliers/{id}/deactivate", "/api/v1/suppliers/{id}/reactivate").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/suppliers/{id}").authenticated();
                    authorize.requestMatchers(HttpMethod.GET, "/api/v1/purchases", "/api/v1/purchases/{id}").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/v1/purchases", "/api/v1/purchases/{id}/confirm",
                                    "/api/v1/purchases/{id}/cancel", "/api/v1/purchases/{id}/items").authenticated()
                            .requestMatchers(HttpMethod.PUT, "/api/v1/purchases/{id}",
                                    "/api/v1/purchases/{id}/items/{itemId}").authenticated()
                            .requestMatchers(HttpMethod.DELETE, "/api/v1/purchases/{id}/items/{itemId}").authenticated();
                    authorize.requestMatchers(HttpMethod.GET, "/api/v1/returns", "/api/v1/sales-orders", "/api/v1/sales-orders/{id}")
                            .authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/v1/sales-orders", "/api/v1/sales-orders/{id}/confirm",
                                    "/api/v1/sales-orders/{id}/complete", "/api/v1/sales-orders/{id}/cancel",
                                    "/api/v1/sales-orders/{id}/items").authenticated()
                            .requestMatchers(HttpMethod.PUT, "/api/v1/sales-orders/{id}",
                                    "/api/v1/sales-orders/{id}/items/{itemId}").authenticated()
                            .requestMatchers(HttpMethod.DELETE, "/api/v1/sales-orders/{id}/items/{itemId}").authenticated()
                            .requestMatchers(HttpMethod.GET, "/api/v1/sales-orders/{orderId}/returns",
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/v1/sales-orders/{orderId}/returns",
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}/items",
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}/cancel",
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}/confirm").authenticated()
                            .requestMatchers(HttpMethod.PUT, "/api/v1/sales-orders/{orderId}/returns/{returnId}",
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}/items/{itemId}").authenticated()
                            .requestMatchers(HttpMethod.DELETE,
                                    "/api/v1/sales-orders/{orderId}/returns/{returnId}/items/{itemId}").authenticated();
                    authorize.requestMatchers(HttpMethod.GET, "/api/v1/inventory/balances",
                                    "/api/v1/inventory/movements")
                            .authenticated();
                    if (inventoryWorkflows) {
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/dashboard/pending-adjustments",
                                        "/api/v1/dashboard/open-stocktakes", "/api/v1/dashboard/my-adjustments").authenticated();
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/stocktakes", "/api/v1/stocktakes/{id}",
                                        "/api/v1/adjustments", "/api/v1/adjustments/{id}").authenticated()
                                .requestMatchers(HttpMethod.POST, "/api/v1/stocktakes",
                                        "/api/v1/stocktakes/{id}/items/{productId}/count",
                                        "/api/v1/adjustments/from-stocktakes/{stocktakeId}",
                                        "/api/v1/adjustments/{id}/approve", "/api/v1/adjustments/{id}/reject",
                                        "/api/v1/adjustments/{id}/cancel").authenticated();
                    }
                    if (customerReleased) {
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/customers", "/api/v1/customers/{id}").authenticated()
                                .requestMatchers(HttpMethod.POST, "/api/v1/customers", "/api/v1/customers/{id}/deactivate", "/api/v1/customers/{id}/reactivate").authenticated()
                                .requestMatchers(HttpMethod.PUT, "/api/v1/customers/{id}").authenticated();
                    }
                    if (staffManagement) {
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/roles", "/api/v1/permissions").authenticated();
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/employees", "/api/v1/employees/{id}").authenticated()
                                .requestMatchers(HttpMethod.POST, "/api/v1/employees", "/api/v1/employees/{id}/lock",
                                        "/api/v1/employees/{id}/unlock").authenticated()
                                .requestMatchers(HttpMethod.PUT, "/api/v1/employees/{id}", "/api/v1/employees/{id}/roles").authenticated();
                    }
                    if (payment) {
                        authorize.requestMatchers(HttpMethod.GET,"/api/v1/dashboard/debt").authenticated();
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/sales-orders/{id}/payments", "/api/v1/sales-orders/{id}/refunds", "/api/v1/sales-orders/{id}/returns/{returnId}/refunds").authenticated()
                                .requestMatchers(HttpMethod.POST, "/api/v1/sales-orders/{id}/payments").authenticated();
                    }
                    if (revenueReports) {
                        authorize.requestMatchers(HttpMethod.GET, "/api/v1/reports/revenue").authenticated();
                    }
                    authorize.requestMatchers(HttpMethod.GET, "/api/v1/reports/access", "/api/v1/reports/overview",
                                    "/api/v1/reports/inventory", "/api/v1/reports/inventory/movements",
                                    "/api/v1/reports/inventory/products/{productId}")
                            .authenticated().anyRequest().denyAll();
                })
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens).csrfTokenRequestHandler(csrfHandler))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(context -> context
                        .securityContextRepository(contexts)
                        .requireExplicitSave(true))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationProvider employeeAuthenticationProvider(EmployeeUserDetailsService users, PasswordEncoder encoder) {
        return new EmployeeAuthenticationProvider(users, encoder);
    }

    @Bean
    AuthenticationManager employeeAuthenticationManager(AuthenticationProvider employeeAuthenticationProvider) {
        return new ProviderManager(employeeAuthenticationProvider);
    }

    @Bean
    SecurityContextRepository securityContextRepository() { return new HttpSessionSecurityContextRepository(); }

    @Bean
    CsrfTokenRepository csrfTokenRepository() { return new HttpSessionCsrfTokenRepository(); }

    @Bean
    XorCsrfTokenRequestAttributeHandler csrfRequestHandler() { return new XorCsrfTokenRequestAttributeHandler(); }

    @Bean
    SessionAuthenticationStrategy loginSessionAuthenticationStrategy(CsrfTokenRepository tokens,
            XorCsrfTokenRequestAttributeHandler handler) {
        var rotateCsrf = new CsrfAuthenticationStrategy(tokens);
        rotateCsrf.setRequestHandler(handler);
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), rotateCsrf));
    }
}
