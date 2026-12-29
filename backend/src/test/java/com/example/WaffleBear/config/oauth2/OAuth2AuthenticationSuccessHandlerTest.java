package com.example.WaffleBear.config.oauth2;

import com.example.WaffleBear.user.model.AuthUserDetails;
import com.example.WaffleBear.user.model.TokenDto;
import com.example.WaffleBear.user.service.AuthService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OAuth2AuthenticationSuccessHandlerTest {
    @Test
    void redirectsWithOnlyASuccessMarkerAndSetsTheHttpOnlyCookie() throws Exception {
        AuthService auth = mock(AuthService.class);
        var handler = new OAuth2AuthenticationSuccessHandler(auth);
        ReflectionTestUtils.setField(handler, "frontendUrl", "https://fileinnout.lumisia.dev");
        ReflectionTestUtils.setField(handler, "secureCookie", true);
        var user = AuthUserDetails.builder().idx(1L).email("a@example.com").id("a@example.com")
                .name("Cloud").role("ROLE_USER").enable(true).build();
        when(auth.issueTokens(1L, "a@example.com", "a@example.com", "Cloud", "ROLE_USER"))
                .thenReturn(new TokenDto.AuthTokenResponse("test-access", "test-refresh"));
        var response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationToken(user, user.getAuthorities(), "google"));
        assertThat(response.getRedirectedUrl()).isEqualTo("https://fileinnout.lumisia.dev/login?oauth=success");
        Cookie cookie = response.getCookie("refresh");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo("test-refresh");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.getDomain()).isNull();
    }
}
