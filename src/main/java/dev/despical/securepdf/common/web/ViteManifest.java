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

package dev.despical.securepdf.common.web;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads Vite's {@code manifest.json} so Thymeleaf templates can reference the
 * content hashed bundle names. Exposed to templates as {@code @vite}.
 *
 * <pre>{@code <script type="module" th:src="${@vite.js('src/entries/home.ts')}"></script>}</pre>
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Component("vite")
@RequiredArgsConstructor
public class ViteManifest {

    private static final String MANIFEST = "static/dist/.vite/manifest.json";
    private static final String PUBLIC_PREFIX = "/dist/";

    private final JsonMapper jsonMapper;

    private volatile Map<String, Entry> entries;

    public String js(String entry) {
        Entry found = entries().get(entry);
        return found == null ? PUBLIC_PREFIX + entry : PUBLIC_PREFIX + found.file();
    }

    /**
     * All stylesheets an entry needs, including the ones of its static imports.
     */
    public List<String> css(String entry) {
        Set<String> result = new LinkedHashSet<>();
        collectCss(entry, result, new LinkedHashSet<>());
        return result.stream().map(file -> PUBLIC_PREFIX + file).toList();
    }

    /**
     * Static imports of an entry, rendered as {@code modulepreload} hints.
     */
    public List<String> preloads(String entry) {
        Set<String> result = new LinkedHashSet<>();
        collectImports(entry, result, new LinkedHashSet<>());
        return result.stream().map(file -> PUBLIC_PREFIX + file).toList();
    }

    private void collectCss(String key, Set<String> result, Set<String> visited) {
        if (!visited.add(key)) {
            return;
        }

        Entry entry = entries().get(key);

        if (entry == null) {
            return;
        }

        result.addAll(entry.css());
        entry.imports().forEach(child -> collectCss(child, result, visited));
    }

    private void collectImports(String key, Set<String> result, Set<String> visited) {
        if (!visited.add(key)) {
            return;
        }

        Entry entry = entries().get(key);

        if (entry == null) {
            return;
        }

        for (String child : entry.imports()) {
            Entry imported = entries().get(child);

            if (imported != null) {
                result.add(imported.file());
            }

            collectImports(child, result, visited);
        }
    }

    private Map<String, Entry> entries() {
        Map<String, Entry> local = entries;

        if (local == null) {
            local = load();
            entries = local;
        }

        return local;
    }

    private Map<String, Entry> load() {
        ClassPathResource resource = new ClassPathResource(MANIFEST);

        if (!resource.exists()) {
            log.warn("Vite manifest {} not found, did the frontend build run?", MANIFEST);
            return Collections.emptyMap();
        }

        try (InputStream input = resource.getInputStream()) {
            JsonNode root = jsonMapper.readTree(input);
            Map<String, Entry> result = new HashMap<>();

            for (Map.Entry<String, JsonNode> field : root.properties()) {
                JsonNode node = field.getValue();
                result.put(field.getKey(), new Entry(node.path("file").asString(), strings(node.path("css")),
                    strings(node.path("imports"))));
            }

            return Map.copyOf(result);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read the Vite manifest", exception);
        }
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asString()));
        return values;
    }

    private record Entry(String file, List<String> css, List<String> imports) {
    }
}
