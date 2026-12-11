package com.computerstore.computer_store_backend.identity.staff;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.ResolvedAccess;
import com.computerstore.computer_store_backend.identity.authorization.RoleResolutionService;
import com.computerstore.computer_store_backend.identity.entity.AppRole;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppRoleRepository;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.identity.repository.UserRoleRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StaffConflictTest {
    @ParameterizedTest
    @ValueSource(strings = {"username", "email"})
    void duplicateAtFlushIdentifiesFieldWithoutLeakingDatabaseError(String field) {
        var users = mock(AppUserRepository.class);
        var roles = mock(AppRoleRepository.class);
        var assignments = mock(UserRoleRepository.class);
        var authorization = mock(RoleResolutionService.class);
        var role = BeanUtils.instantiateClass(AppRole.class);
        when(roles.lockAdminRole()).thenReturn(Optional.of(role));
        when(roles.findByCodeIn(Set.of("MANAGER"))).thenReturn(List.of(role));
        when(authorization.resolveCurrent()).thenReturn(new ResolvedAccess(new CurrentActor(1L, "admin"),
                Set.of(EmployeeRole.ADMIN), Set.of("EMPLOYEE_CREATE", "EMPLOYEE_ROLE_ASSIGN")));
        var violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName()).thenReturn("app_user.uq_app_user_" + field);
        when(users.saveAndFlush(any(AppUser.class)))
                .thenThrow(new DataIntegrityViolationException("private database diagnostic", violation));
        var service = new StaffService(users, roles, assignments, authorization, mock(PasswordEncoder.class),
                mock(UtcTimeProvider.class));

        var failure = assertThrows(BusinessException.class, () -> service.create(new StaffRequests.Create(
                "staff.one", "Staff One", "staff@example.test", "+84 900 000 000",
                "fixture-password".toCharArray(), List.of("MANAGER"))));
        assertEquals(ErrorCode.BUSINESS_CONFLICT, failure.code());
        assertEquals(field, failure.fieldErrors().getFirst().field());
        assertEquals("This " + field + " is already in use.", failure.publicDetail());
    }
}
