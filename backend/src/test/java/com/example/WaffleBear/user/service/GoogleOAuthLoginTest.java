package com.example.WaffleBear.user.service;

import com.example.WaffleBear.user.model.AuthUserDetails;
import com.example.WaffleBear.user.model.User;
import com.example.WaffleBear.user.model.UserAccountStatus;
import com.example.WaffleBear.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.http.MediaType;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DataJpaTest(showSql = false)
@TestPropertySource(properties = {
        "spring.test.database.replace=none",
        "spring.datasource.url=jdbc:h2:mem:googlelogin;MODE=MariaDB;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class GoogleOAuthLoginTest {
    private static final String EMAIL = "user@gmail.com";
    private static final String GOOGLE = """
            {"sub":"google-1","email":"user@gmail.com","email_verified":true,"name":"Cloud"}
            """;
    private static final String NAVER = """
            {"response":{"id":"naver-1","email":"user@gmail.com","name":"Cloud"}}
            """;
    @Autowired UserRepository users;
    private OAuth2UserService service;
    private ClientRegistration google;
    private ClientRegistration naver;

    @BeforeEach
    void setUp() {
        service = new OAuth2UserService(users, PasswordEncoderFactories.createDelegatingPasswordEncoder());
        google = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId("local-test").clientSecret("unused").scope("email", "profile").build();
        naver = ClientRegistration.withRegistrationId("naver")
                .clientId("local-test").clientSecret("unused")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://example.test/callback")
                .authorizationUri("https://example.test/authorize")
                .tokenUri("https://example.test/token").userInfoUri("https://example.test/me")
                .userNameAttributeName("response").build();
    }

    private AuthUserDetails login(ClientRegistration client, String body) {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(client.getProviderDetails().getUserInfoEndpoint().getUri()))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        service.setRestOperations(http);
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                "test-only", Instant.now(), Instant.now().plusSeconds(60));
        return (AuthUserDetails) service.loadUser(new OAuth2UserRequest(client, token));
    }

    private void reject(ClientRegistration client, String body, String code) {
        assertThatThrownBy(() -> login(client, body))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        error -> assertThat(error.getError().getErrorCode()).isEqualTo(code));
    }

    @Test
    void firstAndReturningGoogleLoginUseTheSameAccount() {
        AuthUserDetails first = login(google, GOOGLE);
        assertThat(first.getRole()).isEqualTo("ROLE_USER");
        assertThat(first.isEnabled()).isTrue();
        User user = users.findByGoogleSubject("google-1").orElseThrow();
        assertThat(user.getPassword()).startsWith("{bcrypt}");
        user.setName("Saved name");
        AuthUserDetails again = login(google, GOOGLE);
        assertThat(again.getIdx()).isEqualTo(first.getIdx());
        assertThat(again.getName()).isEqualTo("Saved name");
        assertThat(users.count()).isOne();
    }

    @Test
    void missingIdentityOrUnverifiedEmailNeverRegisters() {
        reject(google, GOOGLE.replace("true", "false"), "invalid_user_info");
        reject(google, GOOGLE.replace("\"sub\"", "\"missing\""), "invalid_user_info");
        reject(google, GOOGLE.replace("google-1", " "), "invalid_user_info");
        reject(google, GOOGLE.replace(EMAIL, ""), "invalid_user_info");
        assertThat(users.count()).isZero();
    }

    @Test
    void existingPasswordAccountCannotBeClaimedByEmail() {
        User local = users.saveAndFlush(User.builder().email(EMAIL).role("ROLE_ADMIN").enable(true).build());
        reject(google, GOOGLE, OAuth2UserService.ACCOUNT_CONFLICT);
        assertThat(local.getGoogleSubject()).isNull();
        assertThat(users.count()).isOne();
    }

    @Test
    void anotherSubjectOrProviderCannotSignInAsTheGoogleAccount() {
        login(google, GOOGLE);
        reject(google, GOOGLE.replace("google-1", "google-2"), OAuth2UserService.ACCOUNT_CONFLICT);
        reject(google, GOOGLE.replace(EMAIL, "other@gmail.com"), OAuth2UserService.ACCOUNT_CONFLICT);
        reject(naver, NAVER, OAuth2UserService.ACCOUNT_CONFLICT);
        assertThat(users.count()).isOne();
    }

    @Test
    void disabledAndSuspendedAccountsCannotObtainAnOAuthSession() {
        login(google, GOOGLE);
        User user = users.findByEmail(EMAIL).orElseThrow();
        user.setEnable(false);
        reject(google, GOOGLE, "oauth2_account_unavailable");
        user.setEnable(true);
        user.setAccountStatus(UserAccountStatus.SUSPENDED);
        reject(google, GOOGLE, "oauth2_account_unavailable");
    }

    @Test
    void naverStillSignsInAndGoogleCannotClaimThatAddress() {
        AuthUserDetails first = login(naver, NAVER);
        assertThat(login(naver, NAVER).getIdx()).isEqualTo(first.getIdx());
        reject(google, GOOGLE, OAuth2UserService.ACCOUNT_CONFLICT);
        assertThat(users.count()).isOne();
    }
}
