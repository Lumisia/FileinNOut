package com.example.WaffleBear.user.service;

import com.example.WaffleBear.user.repository.UserRepository;
import com.example.WaffleBear.user.model.AuthUserDetails;
import com.example.WaffleBear.user.model.User;
import com.example.WaffleBear.user.model.UserAccountStatus;
import com.example.WaffleBear.user.model.UserDto;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OAuth2UserService extends DefaultOAuth2UserService {
    public static final String ACCOUNT_CONFLICT = "oauth2_account_conflict";
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User profile;
        try {
            profile = super.loadUser(userRequest);
        } catch (IllegalArgumentException malformedProfile) {
            // Spring rejects a missing name attribute (Google sub) before returning the profile.
            throw failure("invalid_user_info");
        }
        String provider = userRequest.getClientRegistration().getRegistrationId();
        User user = "google".equals(provider)
                ? googleUser(profile.getAttributes())
                : existingProviderUser(profile.getAttributes(), provider);
        AuthUserDetails principal = AuthUserDetails.from(user);
        if (!principal.isEnabled()) {
            throw failure("oauth2_account_unavailable");
        }
        return principal;
    }

    private User googleUser(Map<String, Object> profile) {
        // Google UserInfo is fetched by Spring with the server-side access token.
        if (!(profile.get("sub") instanceof String subject) || !StringUtils.hasText(subject)
                || subject.length() > 255 || !subject.equals(subject.strip())
                || !(profile.get("email") instanceof String email) || !StringUtils.hasText(email)
                || !Boolean.TRUE.equals(profile.get("email_verified"))) {
            throw failure("invalid_user_info");
        }

        User existing = userRepository.findByGoogleSubject(subject).orElse(null);
        if (existing != null) {
            // MariaDB may compare strings case-insensitively. The subject is case sensitive.
            if (!subject.equals(existing.getGoogleSubject()) || !email.equalsIgnoreCase(existing.getEmail())) {
                throw failure(ACCOUNT_CONFLICT);
            }
            return existing;
        }
        if (userRepository.findByEmail(email).isPresent()) {
            throw failure(ACCOUNT_CONFLICT);
        }

        String name = profile.get("name") instanceof String value && StringUtils.hasText(value)
                ? value : email;
        User user = User.builder()
                .googleSubject(subject)
                .email(email)
                .name(name)
                .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                .enable(true)
                .role("ROLE_USER")
                .accountStatus(UserAccountStatus.ACTIVE)
                .build();
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException concurrentSignup) {
            // A concurrent first login may already own the email or subject. Never fall back to email.
            throw failure(ACCOUNT_CONFLICT);
        }
    }

    private User existingProviderUser(Map<String, Object> profile, String provider) {
        UserDto.OAuth dto = UserDto.OAuth.from(profile, provider);
        if (dto == null || !StringUtils.hasText(dto.email())) {
            throw failure("invalid_user_info");
        }
        User user = userRepository.findByEmail(dto.email())
                .orElseGet(() -> userRepository.save(dto.toEntity()));
        if (user.getGoogleSubject() != null) {
            throw failure(ACCOUNT_CONFLICT);
        }
        return user;
    }

    private static OAuth2AuthenticationException failure(String code) {
        return new OAuth2AuthenticationException(new OAuth2Error(code));
    }
}
