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

package dev.despical.securepdf.cucumber;

import dev.despical.securepdf.admin.auth.LoginService;
import dev.despical.securepdf.admin.user.AdminRole;
import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.admin.user.AdminUserRepository;
import dev.despical.securepdf.cleanup.RetentionJob;
import dev.despical.securepdf.common.ShortID;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentStatus;
import dev.despical.securepdf.settings.RuntimeSettings;
import dev.despical.securepdf.settings.SettingsService;
import dev.despical.securepdf.storage.StorageService;
import dev.despical.securepdf.support.SamplePDFs;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.And;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public class SecurePDFSteps {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private SettingsService settings;

    @Autowired
    private RetentionJob retentionJob;

    @Autowired
    private DocumentRepository documents;

    @Autowired
    private StorageService storage;

    @Autowired
    private LoginService loginService;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<MockHttpServletResponse> responses = new ArrayList<>();
    private RuntimeSettings originalSettings;
    private UUID documentId;
    private String storageKey;
    private LoginService.Outcome lastLogin;

    @Before
    public void rememberSettings() {
        originalSettings = settings.current();
    }

    @After
    public void restoreSettings() {
        settings.update(originalSettings, "test");
    }

    // Uploads

    @When("I upload the {string} PDF")
    public void uploadPdf(String kind) throws Exception {
        upload(pdf(kind), "application/pdf", null);
    }

    @When("I upload the {string} PDF with idempotency key {string}")
    public void uploadPdfWithKey(String kind, String key) throws Exception {
        upload(pdf(kind), "application/pdf", key);
    }

    @When("I upload a text file")
    public void uploadText() throws Exception {
        upload("just some text".getBytes(StandardCharsets.UTF_8), "text/plain", null);
    }

    @Given("the maximum file size is {int} MB")
    public void maximumFileSize(int megabytes) {
        RuntimeSettings current = settings.current();
        settings.update(new RuntimeSettings(current.uploadsEnabled(), megabytes, current.maxPages(),
            current.defaultRetentionDays(), current.maxRetentionDays()), "test");
    }

    @When("I upload a {int} MB file")
    public void uploadLarge(int megabytes) throws Exception {
        byte[] data = new byte[megabytes * 1024 * 1024];
        Arrays.fill(data, (byte) ' ');
        System.arraycopy("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 0, data, 0, 9);
        upload(data, "application/pdf", null);
    }

    @Then("the response status is {int}")
    public void responseStatus(int status) {
        assertThat(last().getStatus()).as(body(last())).isEqualTo(status);
    }

    @And("the risk level is {string}")
    public void riskLevel(String level) throws Exception {
        assertThat(json(last()).get("riskLevel").asString()).isEqualTo(level);
    }

    @And("at least {int} elements were removed")
    public void removed(int count) throws Exception {
        assertThat(json(last()).get("removedCount").asInt()).isGreaterThanOrEqualTo(count);
    }

    @And("the error code is {string}")
    public void errorCode(String code) throws Exception {
        assertThat(json(last()).get("code").asString()).isEqualTo(code);
    }

    @And("the share link opens the viewer")
    public void shareLinkOpens() throws Exception {
        // The link the uploader gets, in its short form.
        String path = java.net.URI.create(json(last()).get("url").asString()).getPath();
        assertThat(path).matches("/d/[0-9A-Za-z]{22}");
        MockHttpServletResponse page = mvc.perform(get(path)).andReturn().getResponse();

        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getContentAsString(StandardCharsets.UTF_8)).contains("id=\"viewerContainer\"");
    }

    @Then("both responses point to the same document")
    public void sameDocument() throws Exception {
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).getStatus()).isEqualTo(201);
        assertThat(responses.get(1).getStatus()).isEqualTo(201);
        assertThat(json(responses.get(1)).get("id").asString()).isEqualTo(json(responses.get(0)).get("id").asString());
    }

    // Sharing

    @And("I change the sharing to {int} days, one-time, with password {string}")
    public void changeSharing(int days, String password) throws Exception {
        JsonNode uploaded = json(responses.getFirst());
        changeSharing(uploaded.get("id").asString(), uploaded.get("deleteToken").asString(),
            "{\"retentionDays\":" + days + ",\"oneTime\":true,\"password\":\"" + password + "\"}");
    }

    @Then("the link is one-time and password protected")
    public void oneTimeAndProtected() throws Exception {
        JsonNode state = json(last());
        assertThat(state.get("oneTime").asBoolean()).isTrue();
        assertThat(state.get("passwordProtected").asBoolean()).isTrue();
    }

    @When("someone without the delete token changes the sharing")
    public void changeSharingWithoutToken() throws Exception {
        changeSharing(json(responses.getFirst()).get("id").asString(), "not-the-token", "{\"oneTime\":false}");
    }

    private void changeSharing(String id, String deleteToken, String body) throws Exception {
        responses.add(mvc.perform(patch("/api/v1/documents/" + id + "/sharing")
            .header("X-Delete-Token", deleteToken)
            .contentType("application/json")
            .content(body)).andReturn().getResponse());
    }

    // Pages

    @When("I upload a PDF with {int} pages")
    public void uploadPages(int count) throws Exception {
        upload(SamplePDFs.pages(count), "application/pdf", null);
        assertThat(last().getStatus()).as(body(last())).isEqualTo(201);
    }

    @And("I keep pages {string} for everyone")
    public void keepPages(String pages) throws Exception {
        changePages(json(responses.getFirst()).get("deleteToken").asString(), pages);
    }

    @When("someone without the delete token keeps pages {string}")
    public void keepPagesWithoutToken(String pages) throws Exception {
        changePages("not-the-token", pages);
    }

    @When("I bring every page back")
    public void resetPages() throws Exception {
        JsonNode uploaded = json(responses.getFirst());
        responses.add(mvc.perform(delete("/api/v1/documents/" + uploaded.get("id").asString() + "/page-order")
            .header("X-Delete-Token", uploaded.get("deleteToken").asString())).andReturn().getResponse());
    }

    @And("the shared file has {int} pages")
    public void sharedFilePages(int count) throws Exception {
        JsonNode layout = json(last());
        assertThat(layout.get("pageCount").asInt()).isEqualTo(count);

        MockHttpServletResponse file = mvc.perform(get(layout.get("fileUrl").asString())).andReturn().getResponse();
        assertThat(file.getStatus()).isEqualTo(200);

        try (PDDocument document = Loader.loadPDF(file.getContentAsByteArray())) {
            assertThat(document.getNumberOfPages()).isEqualTo(count);
        }
    }

    @And("only the uploader still gets all {int} pages")
    public void uploaderGetsEveryPage(int count) throws Exception {
        String fileUrl = json(last()).get("fileUrl").asString();
        String deleteToken = json(responses.getFirst()).get("deleteToken").asString();

        MockHttpServletResponse file = mvc.perform(get(fileUrl).header("X-Delete-Token", deleteToken)).andReturn().getResponse();
        assertThat(file.getStatus()).isEqualTo(200);
        try (PDDocument document = Loader.loadPDF(file.getContentAsByteArray())) {
            assertThat(document.getNumberOfPages()).isEqualTo(count);
        }

        assertThat(mvc.perform(get(fileUrl).header("X-Delete-Token", "not-the-token")).andReturn().getResponse().getStatus())
            .isEqualTo(403);
    }

    /**
     * The layout the uploader's page change returned, with the link's access token.
     */
    private JsonNode uploaderLayout;

    @And("a visitor keeps pages {string}")
    public void visitorKeepsPages(String pages) throws Exception {
        if (uploaderLayout == null) {
            uploaderLayout = json(responses.get(1));
        }

        responses.add(mvc.perform(put("/api/v1/documents/" + json(responses.getFirst()).get("id").asString() + "/page-order")
            .header("X-Access-Token", uploaderLayout.get("accessToken").asString())
            .contentType("application/json")
            .content("{\"pages\":[" + pages + "]}")).andReturn().getResponse());
    }

    @And("I let visitors edit the pages")
    public void letVisitorsEdit() throws Exception {
        uploaderLayout = json(last());
        JsonNode uploaded = json(responses.getFirst());
        changeSharing(uploaded.get("id").asString(), uploaded.get("deleteToken").asString(), "{\"editable\":true}");
        assertThat(json(last()).get("editable").asBoolean()).isTrue();
    }

    @And("the visitor got a copy with {int} pages")
    public void visitorGotCopy(int count) throws Exception {
        JsonNode layout = json(last());
        JsonNode fork = layout.get("fork");
        assertThat(fork.isNull()).isFalse();
        assertThat(fork.get("id").asString()).isNotEqualTo(json(responses.getFirst()).get("id").asString());
        assertThat(fork.get("deleteToken").asString()).isNotBlank();
        sharedFilePages(count);
    }

    @And("no copy was made")
    public void noCopy() throws Exception {
        assertThat(json(last()).get("fork").isNull()).isTrue();
    }

    @And("the original link still has {int} pages")
    public void originalStillHas(int count) throws Exception {
        MockHttpServletResponse file = mvc.perform(get(uploaderLayout.get("fileUrl").asString())).andReturn().getResponse();
        assertThat(file.getStatus()).isEqualTo(200);

        try (PDDocument document = Loader.loadPDF(file.getContentAsByteArray())) {
            assertThat(document.getNumberOfPages()).isEqualTo(count);
        }
    }

    @When("the copy's owner keeps pages {string}")
    public void copyOwnerKeepsPages(String pages) throws Exception {
        JsonNode fork = json(last()).get("fork");
        responses.add(mvc.perform(put("/api/v1/documents/" + fork.get("id").asString() + "/page-order")
            .header("X-Delete-Token", fork.get("deleteToken").asString())
            .contentType("application/json")
            .content("{\"pages\":[" + pages + "]}")).andReturn().getResponse());
    }

    private static final String MARK = "{\"id\":\"mark-one\",\"page\":%d,\"style\":\"highlight\",\"color\":\"#facc15\","
        + "\"rects\":[{\"x\":0.1,\"y\":0.1,\"w\":0.3,\"h\":0.02}],\"text\":\"Hello\",\"createdAt\":1}";

    /**
     * The copy a visitor's mark made, kept for the steps after it.
     */
    private JsonNode copy;

    @And("a visitor marks page {int} of the link")
    public void visitorMarks(int page) throws Exception {
        uploaderLayout = json(last());
        responses.add(mvc.perform(post("/api/v1/documents/" + json(responses.getFirst()).get("id").asString() + "/fork")
            .header("X-Access-Token", uploaderLayout.get("accessToken").asString())
            .contentType("application/json")
            .content("{\"marks\":[" + MARK.formatted(page) + "]}")).andReturn().getResponse());
        copy = json(last()).get("fork");
    }

    @And("the copy's page carries the mark")
    public void copyCarriesMark() throws Exception {
        assertThat(copyPage()).contains("data-marks=").contains("mark-one");
    }

    @And("the copy's page carries no marks")
    public void copyCarriesNoMarks() throws Exception {
        assertThat(copyPage()).doesNotContain("mark-one").doesNotContain("data-marks=");
    }

    private String copyPage() throws Exception {
        String path = java.net.URI.create(copy.get("url").asString()).getPath();
        MockHttpServletResponse page = mvc.perform(get(path)).andReturn().getResponse();
        assertThat(page.getStatus()).isEqualTo(200);
        return page.getContentAsString(StandardCharsets.UTF_8);
    }

    @When("the copy's owner removes every mark")
    public void copyOwnerRemovesMarks() throws Exception {
        responses.add(mvc.perform(put("/api/v1/documents/" + copy.get("id").asString() + "/marks")
            .header("X-Delete-Token", copy.get("deleteToken").asString())
            .contentType("application/json")
            .content("{\"marks\":[]}")).andReturn().getResponse());
    }

    @When("the uploader tries to keep marks on the original")
    public void uploaderKeepsMarks() throws Exception {
        JsonNode uploaded = json(responses.getFirst());
        responses.add(mvc.perform(put("/api/v1/documents/" + uploaded.get("id").asString() + "/marks")
            .header("X-Delete-Token", uploaded.get("deleteToken").asString())
            .contentType("application/json")
            .content("{\"marks\":[" + MARK.formatted(1) + "]}")).andReturn().getResponse());
    }

    private void changePages(String deleteToken, String pages) throws Exception {
        responses.add(mvc.perform(put("/api/v1/documents/" + json(responses.getFirst()).get("id").asString() + "/page-order")
            .header("X-Delete-Token", deleteToken)
            .contentType("application/json")
            .content("{\"pages\":[" + pages + "]}")).andReturn().getResponse());
    }

    // Fake virus

    private byte[] fakeVirus;

    @When("I download the fake virus in {string}")
    public void downloadFakeVirus(String lang) throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/pwned/download").param("lang", lang)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Content-Disposition")).contains("attachment");
        fakeVirus = response.getContentAsByteArray();
    }

    @Then("it is a {int} page PDF")
    public void pageCount(int count) throws Exception {
        try (PDDocument document = Loader.loadPDF(fakeVirus)) {
            assertThat(document.getNumberOfPages()).isEqualTo(count);
        }
    }

    @And("it opens the pwned page when opened")
    public void opensPwnedPage() throws Exception {
        try (PDDocument document = Loader.loadPDF(fakeVirus)) {
            assertThat(document.getDocumentCatalog().getOpenAction())
                .isInstanceOfSatisfying(PDActionURI.class, action -> assertThat(action.getURI()).endsWith("/pwned"));
        }
    }

    @When("I upload the fake virus")
    public void uploadFakeVirus() throws Exception {
        upload(fakeVirus, "application/pdf", null);
    }

    // Retention

    @Given("an uploaded document that expired yesterday")
    public void expiredDocument() throws Exception {
        upload(SamplePDFs.unique(), "application/pdf", null);
        assertThat(last().getStatus()).as(body(last())).isEqualTo(201);

        documentId = UUID.fromString(json(last()).get("id").asString());
        String sha = jdbc.queryForObject("select blob_sha256 from document where id = ?", String.class, documentId);
        storageKey = jdbc.queryForObject("select storage_key from pdf_blob where original_sha256 = ?", String.class, sha);
        assertThat(storage.exists(storageKey)).isTrue();

        jdbc.update("update document set expires_at = now() - interval '1 day' where id = ?", documentId);
        jdbc.update("update pdf_blob set last_used_at = now() - interval '2 days' where original_sha256 = ?", sha);
    }

    @When("the retention job runs")
    public void runRetention() {
        retentionJob.runOnce();
    }

    @Then("the document status is {string}")
    public void documentStatus(String status) {
        assertThat(documents.findById(documentId)).get()
            .satisfies(document -> assertThat(document.getStatus()).isEqualTo(DocumentStatus.valueOf(status)));
    }

    @And("its file is gone from disk")
    public void fileGone() {
        assertThat(storage.exists(storageKey)).isFalse();
    }

    @And("the share link answers with status {int}")
    public void shareLinkStatus(int status) throws Exception {
        assertThat(mvc.perform(get("/d/" + ShortID.encode(documentId))).andReturn().getResponse().getStatus()).isEqualTo(status);
    }

    // Admin

    @When("someone signs in as {string} with a wrong password {int} times")
    public void wrongPasswords(String username, int times) {
        for (int i = 0; i < times; i++) {
            lastLogin = loginService.authenticate(username, "definitely-wrong-" + i);
        }
    }

    @Then("the last attempt reports the account as locked")
    public void reportedLocked() {
        assertThat(lastLogin.status()).isEqualTo(LoginService.Status.LOCKED);
        assertThat(lastLogin.lockedUntil()).isNotNull();
    }

    @And("signing in as {string} with the right password is still refused")
    public void stillLocked(String username) {
        assertThat(loginService.authenticate(username, "correct-horse-battery").status())
            .isEqualTo(LoginService.Status.LOCKED);
    }

    // A browser: cookies kept between requests, CSRF tokens read from the forms.

    private final Map<String, String> cookieJar = new HashMap<>();

    @Autowired
    private AdminUserRepository adminUsers;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockHttpServletResponse browse(MockHttpServletRequestBuilder request) throws Exception {
        if (!cookieJar.isEmpty()) {
            request.cookie(cookieJar.entrySet().stream().map(entry -> new Cookie(entry.getKey(), entry.getValue())).toArray(Cookie[]::new));
        }

        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();

        for (String header : response.getHeaders(HttpHeaders.SET_COOKIE)) {
            String pair = header.split(";", 2)[0];
            String name = pair.substring(0, pair.indexOf('='));
            String value = pair.substring(pair.indexOf('=') + 1);
            if (value.isEmpty() || header.contains("Max-Age=0")) cookieJar.remove(name); else cookieJar.put(name, value);
        }

        return response;
    }

    private String formToken(String path) throws Exception {
        String html = browse(get(path)).getContentAsString();
        Matcher matcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertThat(matcher.find()).as("a CSRF token on " + path).isTrue();
        return matcher.group(1);
    }

    @Given("an owner {string} with the password {string}")
    public void ownerAccount(String username, String password) {
        AdminUser user = new AdminUser();
        user.setUsername(username);
        user.setDisplayName(username);
        user.setRole(AdminRole.OWNER);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setCreatedAt(Instant.now());
        adminUsers.save(user);
    }

    @When("{string} signs in through the sign-in form with {string}")
    public void signInThroughForm(String username, String password) throws Exception {
        cookieJar.clear();
        String token = formToken("/admin/login");
        MockHttpServletResponse response = browse(post("/admin/login")
            .param("_csrf", token).param("username", username).param("password", password));
        assertThat(response.getRedirectedUrl()).endsWith("/admin");
    }

    @And("adds the admin {string} through the admins page")
    public void addAdminThroughForm(String username) throws Exception {
        // A page in between, as in a real visit, must not spoil the form's token.
        browse(get("/admin"));
        String token = formToken("/admin/admins");
        browse(get("/admin/settings"));
        responses.add(browse(post("/admin/admins")
            .param("_csrf", token).param("username", username).param("displayName", "").param("role", "ADMIN")));
    }

    @And("{string} is an admin")
    public void isAdmin(String username) {
        assertThat(adminUsers.findAll()).anySatisfy(user -> {
            assertThat(user.getUsername()).isEqualTo(username);
            assertThat(user.getRole()).isEqualTo(AdminRole.ADMIN);
        });
    }

    @And("changes the password from {string} to {string}")
    public void changePasswordThroughForm(String current, String next) throws Exception {
        String token = formToken("/admin/account");
        MockHttpServletResponse changed = browse(post("/admin/account/password")
            .param("_csrf", token).param("current", current).param("next", next).param("confirm", next));
        assertThat(changed.getRedirectedUrl()).startsWith("/admin/account?");
        responses.add(browse(get(changed.getRedirectedUrl())));
    }

    @Then("the account page says {string}")
    public void accountPageSays(String text) throws Exception {
        assertThat(last().getStatus()).isEqualTo(200);
        assertThat(last().getContentAsString(StandardCharsets.UTF_8)).contains(text).contains("</html>");
    }

    @And("only one session of {string} remains")
    public void oneSessionRemains(String username) {
        UUID id = adminUsers.findByUsername(username).orElseThrow().getId();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_refresh_token WHERE admin_id = ?", Integer.class, id))
            .isEqualTo(1);
    }

    private List<UUID> uploadedIds() throws Exception {
        List<UUID> ids = new ArrayList<>();

        for (MockHttpServletResponse response : responses) {
            if (response.getStatus() == 201 && response.getContentAsString().contains("deleteToken")) {
                ids.add(UUID.fromString(json(response).get("id").asString()));
            }
        }

        return ids;
    }

    @And("removes the uploaded documents together from the documents page")
    public void bulkRemove() throws Exception {
        String token = formToken("/admin/documents");
        MockHttpServletRequestBuilder request = post("/admin/documents/bulk-remove").param("_csrf", token);

        for (UUID id : uploadedIds()) {
            request.param("ids", id.toString());
        }

        MockHttpServletResponse removed = browse(request);
        assertThat(removed.getStatus()).isEqualTo(302);
        responses.add(browse(get(removed.getRedirectedUrl())));
    }

    @Then("the documents page says {string}")
    public void documentsPageSays(String text) throws Exception {
        assertThat(last().getStatus()).isEqualTo(200);
        assertThat(last().getContentAsString(StandardCharsets.UTF_8)).contains(text).contains("</html>");
    }

    @And("the uploaded documents are removed")
    public void uploadedRemoved() throws Exception {
        assertThat(uploadedIds()).hasSize(2).allSatisfy(id ->
            assertThat(documents.findById(id).orElseThrow().getStatus()).isEqualTo(DocumentStatus.REMOVED));
    }

    @When("I open {string} without signing in")
    public void openAnonymously(String path) throws Exception {
        responses.add(mvc.perform(get(path)).andReturn().getResponse());
    }

    @Then("I am sent to the sign-in page")
    public void sentToSignIn() {
        assertThat(last().getStatus()).isEqualTo(302);
        assertThat(last().getRedirectedUrl()).endsWith("/admin/login");
    }

    // Helpers

    private void upload(byte[] content, String contentType, String idempotencyKey) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/documents")
            .file(new MockMultipartFile("file", "file.pdf", contentType, content));

        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }

        responses.add(mvc.perform(request).andReturn().getResponse());
    }

    private static byte[] pdf(String kind) {
        return switch (kind) {
            case "clean" -> SamplePDFs.clean();
            case "malicious" -> SamplePDFs.malicious();
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private MockHttpServletResponse last() {
        return responses.getLast();
    }

    private static JsonNode json(MockHttpServletResponse response) throws Exception {
        return JSON.readTree(body(response));
    }

    private static String body(MockHttpServletResponse response) {
        try {
            return response.getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception exception) {
            return "";
        }
    }
}
