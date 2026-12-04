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

package dev.despical.securepdf.settings;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the settings an admin can change while the site runs, such as the default retention or whether uploads are
 * open.
 *
 * Each setting is one row: its key, its value as text, and who changed it last and when. Settings that were never
 * changed have no row and use the defaults from the application's configuration.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface AppSettingRepository extends JpaRepository<AppSetting, String> {
}
