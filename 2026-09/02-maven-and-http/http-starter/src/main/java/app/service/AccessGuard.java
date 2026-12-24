package app.service;

import app.exception.ForbiddenException;
import app.model.Driver;
import app.model.UserAccount;
import app.security.CurrentUser;
import org.springframework.stereotype.Component;

@Component
public class AccessGuard {

    public void requireAuthenticated(CurrentUser currentUser) {
        if (currentUser == null || currentUser.id() == null) {
            throw new ForbiddenException("Authentication required");
        }
    }

    public void requireAdmin(CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        if (!currentUser.isAdmin()) {
            throw new ForbiddenException("Admin role required");
        }
    }

    public void requireDriverAccess(Driver driver, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        if (currentUser.isAdmin()) {
            return;
        }
        UserAccount owner = driver.getOwner();
        if (owner == null || !owner.getId().equals(currentUser.id())) {
            throw new ForbiddenException("Access denied to another user's resource");
        }
    }

    public boolean canViewDriver(Driver driver, CurrentUser currentUser) {
        return driver != null && (currentUser.isAdmin()
                || (driver.getOwner() != null && driver.getOwner().getId().equals(currentUser.id())));
    }
}
