
package com.huellasdulces.config;

import com.huellasdulces.model.Customer;
import com.huellasdulces.repository.CustomerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SecurityConfigTest {

    @Mock
    private CustomerRepository customerRepository;

    private SecurityConfig securityConfig;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        securityConfig = new SecurityConfig();
        passwordEncoder = new BCryptPasswordEncoder();
    }

    @Test
    void shouldLoadConfiguredAdminAndDefaultUser() {
        UserDetailsService service = securityConfig.userDetailsService(
                "  administrador  ",
                "admin-secret",
                "user-secret",
                passwordEncoder,
                customerRepository
        );

        UserDetails admin = service.loadUserByUsername("administrador");
        UserDetails user = service.loadUserByUsername("usuario");

        assertEquals("administrador", admin.getUsername());
        assertTrue(passwordEncoder.matches("admin-secret", admin.getPassword()));
        assertTrue(admin.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));

        assertEquals("usuario", user.getUsername());
        assertTrue(passwordEncoder.matches("user-secret", user.getPassword()));
        assertTrue(user.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_USER")));

        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldUseDefaultAdminUsernameWhenConfiguredUsernameIsNull() {
        UserDetailsService service = securityConfig.userDetailsService(
                null,
                "admin-secret",
                null,
                passwordEncoder,
                customerRepository
        );

        UserDetails admin = service.loadUserByUsername("HuellasAdmin");

        assertEquals("HuellasAdmin", admin.getUsername());
        assertTrue(passwordEncoder.matches("admin-secret", admin.getPassword()));
    }

    @Test
    void shouldUseDefaultAdminUsernameWhenConfiguredUsernameIsBlank() {
        UserDetailsService service = securityConfig.userDetailsService(
                "   ",
                "admin-secret",
                null,
                passwordEncoder,
                customerRepository
        );

        UserDetails admin = service.loadUserByUsername("HuellasAdmin");

        assertEquals("HuellasAdmin", admin.getUsername());
    }

    @Test
    void shouldFallbackToCustomerRepositoryWhenUserIsNotDefault() {
        Customer customer = Customer.builder()
                .username("cliente")
                .passwordHash("encoded-password")
                .build();

        when(customerRepository.findByUsernameIgnoreCase("cliente"))
                .thenReturn(Optional.of(customer));

        UserDetailsService service = securityConfig.userDetailsService(
                "admin",
                "admin-secret",
                "user-secret",
                passwordEncoder,
                customerRepository
        );

        UserDetails result = service.loadUserByUsername("cliente");

        assertEquals("cliente", result.getUsername());
        assertEquals("encoded-password", result.getPassword());
        assertTrue(result.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_USER")));

        verify(customerRepository).findByUsernameIgnoreCase("cliente");
    }

    @Test
    void shouldThrowExceptionWhenCustomerDoesNotExist() {
        when(customerRepository.findByUsernameIgnoreCase("inexistente"))
                .thenReturn(Optional.empty());

        UserDetailsService service = securityConfig.userDetailsService(
                "admin",
                "admin-secret",
                null,
                passwordEncoder,
                customerRepository
        );

        UsernameNotFoundException exception = assertThrows(
                UsernameNotFoundException.class,
                () -> service.loadUserByUsername("inexistente")
        );

        assertEquals("Usuario no encontrado", exception.getMessage());
    }

    @Test
    void shouldIgnoreBlankAdminAndUserPasswords() {
        UserDetailsService service = securityConfig.userDetailsService(
                "admin",
                "   ",
                "",
                passwordEncoder,
                customerRepository
        );

        when(customerRepository.findByUsernameIgnoreCase("admin"))
                .thenReturn(Optional.empty());

        assertThrows(
                UsernameNotFoundException.class,
                () -> service.loadUserByUsername("admin")
        );

        verify(customerRepository).findByUsernameIgnoreCase("admin");
    }

    @Test
    void shouldHandleNullAdminAndUserPasswords() {
        UserDetailsService service = securityConfig.userDetailsService(
                "admin",
                null,
                null,
                passwordEncoder,
                customerRepository
        );

        when(customerRepository.findByUsernameIgnoreCase("admin"))
                .thenReturn(Optional.empty());

        assertThrows(
                UsernameNotFoundException.class,
                () -> service.loadUserByUsername("admin")
        );
    }

    @Test
    void shouldConvertValidJwtRoles() {
        JwtAuthenticationConverter converter =
                securityConfig.jwtAuthenticationConverter();

        Jwt jwt = Jwt.withTokenValue("valid-token")
                .header("alg", "none")
                .subject("adrian")
                .claim("roles", List.of("ROLE_ADMIN", "ROLE_USER"))
                .build();

        var authentication = converter.convert(jwt);

        assertNotNull(authentication);

        List<String> authorities = authentication.getAuthorities()
                .stream()
                .map(a -> a.getAuthority())
                .filter(role -> role.startsWith("ROLE_"))
                .sorted()
                .collect(Collectors.toList());

        assertEquals(
                List.of("ROLE_ADMIN", "ROLE_USER"),
                authorities
        );
    }

    @Test
    void shouldReturnNoAuthoritiesWhenRolesClaimIsNull() {
        JwtAuthenticationConverter converter =
                securityConfig.jwtAuthenticationConverter();

        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("adrian")
                .build();

        var authentication = converter.convert(jwt);

        assertNotNull(authentication);

        assertFalse(authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().startsWith("ROLE_")));
    }

    @Test
    void shouldIgnoreRolesWithoutRolePrefix() {
        JwtAuthenticationConverter converter =
                securityConfig.jwtAuthenticationConverter();

        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("adrian")
                .claim("roles", List.of("ADMIN", "USER", "SCOPE_READ"))
                .build();

        var authentication = converter.convert(jwt);

        assertNotNull(authentication);

        assertFalse(authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().startsWith("ROLE_")));
    }

    @Test
    void shouldIgnoreNullRolesAndKeepValidRoles() {
        JwtAuthenticationConverter converter =
                securityConfig.jwtAuthenticationConverter();

        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("adrian")
                .claim("roles", Arrays.asList(
                        null,
                        "ADMIN",
                        "ROLE_USER"
                ))
                .build();

        var authentication = converter.convert(jwt);

        assertNotNull(authentication);

        List<String> authorities = authentication.getAuthorities()
                .stream()
                .map(a -> a.getAuthority())
                .filter(role -> role.startsWith("ROLE_"))
                .collect(Collectors.toList());

        assertEquals(List.of("ROLE_USER"), authorities);
    }
}
