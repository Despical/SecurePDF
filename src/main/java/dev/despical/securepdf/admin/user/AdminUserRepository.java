/*
 * SecurePDF - Safe PDF viewing with content disarm and reconstruction.
 * Copyright (C) 2026  Berke Akçen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package dev.despical.securepdf.admin.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the people who can sign in to the admin panel.
 *
 * Usernames are compared without regard to case everywhere (signing in, creating an account), so "Admin" and
 * "admin" are the same person. Accounts are never deleted, only disabled, so the audit log keeps pointing at a
 * name that still exists.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface AdminUserRepository extends JpaRepository<AdminUser, UUID> {

    /**
     * Looks up the account to sign in with.
     *
     * @param username the name as typed on the sign-in page, in any case
     * @return the account with that name, or empty when there is none
     */
    @Query("select a from AdminUser a where lower(a.username) = lower(:username)")
    Optional<AdminUser> findByUsername(String username);

    /**
     * Tells whether a name is taken, before a new account is created with it.
     *
     * @param username the wanted name, in any case
     * @return true when an account with that name exists, enabled or not
     */
    boolean existsByUsernameIgnoreCase(String username);

    /**
     * Every account for the users page, the oldest first, so the account made at setup stays on top.
     *
     * @return all accounts, disabled ones included
     */
    List<AdminUser> findAllByOrderByCreatedAtAsc();

    /**
     * Counts the enabled accounts with a role. Used to refuse disabling or demoting the last owner, which would leave
     * nobody able to manage the other accounts.
     *
     * @param role the role to count
     * @return how many enabled accounts have it
     */
    long countByRoleAndEnabledTrue(AdminRole role);
}
