package com.scivicslab.k8spups.tool;

import io.smallrye.jwt.auth.principal.DefaultJWTCallerPrincipal;
import org.jose4j.jwt.JwtClaims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The roles as the dashboard reads them: {@code idToken.getClaim("realm_access")} of the ID token that Quarkus OIDC hands to
 * the controller (an {@code OidcJwtCallerPrincipal}, a {@link DefaultJWTCallerPrincipal}). Its nested claims are
 * jakarta.json values (a JsonObject whose "roles" is a JsonArray of JsonString), not Java Strings; the earlier tests passed
 * plain Java lists only. Claims as Keycloak issued them for testadmin of realm pups (2026-12-21, plan
 * PupsLoginRealmMigration_261212_oo01 step 6: the Feed Aggregator card was missing although the token had the role).
 */
class JwtRoleExtractionFromIdTokenTest {

    @Test
    @DisplayName("roles of a real ID token (jakarta.json values) are read")
    @SuppressWarnings("unchecked")
    void rolesFromTheIdTokenClaim() throws Exception {
        JwtClaims claims = JwtClaims.parse("""
            {"iss":"https://192.168.5.25/pups-auth/realms/pups","sub":"s","preferred_username":"testadmin",
             "realm_access":{"roles":["offline_access","uma_authorization","default-roles-pups"]}}""");
        DefaultJWTCallerPrincipal idToken = new DefaultJWTCallerPrincipal(claims);
        Map<String, Object> realmAccess = idToken.getClaim("realm_access");
        Map<String, Object> resourceAccess = idToken.getClaim("resource_access");
        assertEquals(List.of("offline_access", "uma_authorization", "default-roles-pups"),
            JwtRoleExtractor.extractRoles(realmAccess, resourceAccess));
    }
}
