package app.security;

import app.model.Role;
import app.model.UserAccount;
import app.repository.UserRepository;
import app.service.AuthService;
import app.web.dto.UserResponse;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class AdminBootstrapTest {

    private TransactionTemplate noopTx() {
        TransactionTemplate tx = Mockito.mock(TransactionTemplate.class);
        doAnswer(inv -> {
            Consumer<Object> action = inv.getArgument(0);
            action.accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        return tx;
    }

    @Test
    void testDoesNothingWhenNoEnvVarsProvided() {
        UserRepository repo = Mockito.mock(UserRepository.class);
        AuthService auth = Mockito.mock(AuthService.class);
        AdminBootstrap bootstrap = new AdminBootstrap(repo, auth, noopTx(), "", "");

        bootstrap.run(new DefaultApplicationArguments());

        verifyNoInteractions(repo, auth);
    }

    @Test
    void testFailsWhenOnlyOneEnvVarProvided() {
        UserRepository repo = Mockito.mock(UserRepository.class);
        AuthService auth = Mockito.mock(AuthService.class);
        AdminBootstrap bootstrap = new AdminBootstrap(repo, auth, noopTx(), "admin", "");

        assertThrows(IllegalStateException.class, () -> bootstrap.run(new DefaultApplicationArguments()));
        verifyNoInteractions(auth);
    }

    @Test
    void testCreatesAdminWhenMissing() {
        UserRepository repo = Mockito.mock(UserRepository.class);
        AuthService auth = Mockito.mock(AuthService.class);
        when(repo.findByUsernameIgnoreCase("rootadmin")).thenReturn(Optional.empty());
        when(auth.createUser(null, "rootadmin", "StrongPass!9", Role.ADMIN))
                .thenReturn(new UserResponse("u-1", "rootadmin", Role.ADMIN));

        AdminBootstrap bootstrap = new AdminBootstrap(repo, auth, noopTx(), "rootadmin", "StrongPass!9");
        bootstrap.run(new DefaultApplicationArguments());

        verify(auth).createUser(null, "rootadmin", "StrongPass!9", Role.ADMIN);
    }

    @Test
    void testFailsIfUsernameAlreadyBelongsToRegularUser() {
        UserRepository repo = Mockito.mock(UserRepository.class);
        AuthService auth = Mockito.mock(AuthService.class);
        when(repo.findByUsernameIgnoreCase("alice"))
                .thenReturn(Optional.of(new UserAccount("u-1", "alice", "hash", Role.USER)));

        AdminBootstrap bootstrap = new AdminBootstrap(repo, auth, noopTx(), "alice", "StrongPass!9");
        assertThrows(IllegalStateException.class, () -> bootstrap.run(new DefaultApplicationArguments()));
        verifyNoInteractions(auth);
    }
}
