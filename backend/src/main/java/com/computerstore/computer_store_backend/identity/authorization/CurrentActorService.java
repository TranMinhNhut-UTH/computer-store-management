package com.computerstore.computer_store_backend.identity.authorization;

import com.computerstore.computer_store_backend.identity.dto.response.CurrentUserResponse;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.identity.security.EmployeePrincipal;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CurrentActorService {
    private final AppUserRepository users;

    public CurrentActorService(AppUserRepository users) { this.users = users; }

    /** Identity is taken exclusively from the authenticated employee principal, never client input. */
    @Transactional(readOnly = true)
    public CurrentActor requireActor() {
        var account = requireAccount();
        return new CurrentActor(account.principal().getUserId(), account.principal().getUsername(), account.user().getSessionVersion());
    }

    @Transactional(readOnly = true)
    public CurrentUserResponse requireCurrentUser() {
        var account = requireAccount();
        return new CurrentUserResponse(account.principal().getUserId().toString(), account.principal().getUsername(), account.user().getFullName());
    }

    private VerifiedAccount requireAccount() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken
                || !(authentication.getPrincipal() instanceof EmployeePrincipal principal)
                || !principal.isEnabled() || principal.getUserId() == null || principal.getUserId() <= 0
                || principal.getUsername() == null || principal.getUsername().isBlank()) {
            throw unauthenticated();
        }
        var user = users.findById(principal.getUserId()).orElseThrow(CurrentActorService::unauthenticated);
        if (!EmployeePrincipal.matchesAccount(principal, user.getUsername(), user.getActive(), user.getSessionVersion())) {
            throw unauthenticated();
        }
        return new VerifiedAccount(principal, user);
    }

    private record VerifiedAccount(EmployeePrincipal principal, AppUser user) {}

    private static BusinessException unauthenticated() {
        return new BusinessException(ErrorCode.UNAUTHENTICATED, ErrorCode.UNAUTHENTICATED.detail());
    }
}
