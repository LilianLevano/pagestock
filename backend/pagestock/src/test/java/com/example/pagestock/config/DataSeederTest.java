package com.example.pagestock.config;

import com.example.pagestock.catalog.repository.AuthorRepository;
import com.example.pagestock.catalog.repository.BookRepository;
import com.example.pagestock.catalog.repository.CategoryRepository;
import com.example.pagestock.user.model.Role;
import com.example.pagestock.user.model.User;
import com.example.pagestock.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Mockito activeren: geen Spring-context, geen databank nodig
@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    @Mock
    private BookRepository bookRepository;

    @Mock
    private AuthorRepository authorRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private UserRepository userRepository;

    // Echte BCrypt-encoder (lage sterkte, dus snel), zodat we kunnen nagaan welk wachtwoord bij een hash hoort
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    @BeforeEach
    void catalogusBestaatAl() {
        // De catalogus bestaat al: deze tests gaan alleen over de testaccounts
        when(bookRepository.count()).thenReturn(1L);
    }

    @Test
    void run_buitenProductie_maaktDeTestaccountsMetDeGekendeWachtwoorden() {
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());

        seeder(false, "", "").run();

        Map<String, User> users = savedUsers();
        assertTrue(passwordEncoder.matches("admin1234", users.get("admin@gmail.com").getPassword()));
        assertTrue(passwordEncoder.matches("user1234", users.get("user@gmail.com").getPassword()));
        assertTrue(passwordEncoder.matches("Password1234", users.get("testadmin@test.com").getPassword()));
    }

    @Test
    void run_maaktEenTestadminMetAlleenLeesrechten() {
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());

        seeder(false, "", "").run();

        assertEquals(Role.READONLY_ADMIN, savedUsers().get("testadmin@test.com").getRole());
    }

    @Test
    void run_inProductie_houdtHetPubliekeWachtwoordVanDeTestadmin() {
        // De testadmin kan niets wijzigen: zijn wachtwoord mag ook in productie publiek zijn
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());

        seeder(true, "geheim-admin-wachtwoord", "geheim-user-wachtwoord").run();

        assertTrue(passwordEncoder.matches("Password1234", savedUsers().get("testadmin@test.com").getPassword()));
    }

    @Test
    void run_buitenProductie_laatBestaandeAccountsOngemoeid() {
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.of(new User()));

        seeder(false, "", "").run();

        verify(userRepository, never()).save(any());
    }

    @Test
    void run_inProductie_gebruiktDeIngesteldeWachtwoorden() {
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());

        seeder(true, "geheim-admin-wachtwoord", "geheim-user-wachtwoord").run();

        Map<String, User> users = savedUsers();
        assertTrue(passwordEncoder.matches("geheim-admin-wachtwoord", users.get("admin@gmail.com").getPassword()));
        assertTrue(passwordEncoder.matches("geheim-user-wachtwoord", users.get("user@gmail.com").getPassword()));
    }

    @Test
    void run_inProductieZonderWachtwoord_geeftGeenGekendWachtwoord() {
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());

        seeder(true, "", "").run();

        Map<String, User> users = savedUsers();
        String adminHash = users.get("admin@gmail.com").getPassword();
        String userHash = users.get("user@gmail.com").getPassword();
        assertFalse(passwordEncoder.matches("admin1234", adminHash));
        assertFalse(passwordEncoder.matches("", adminHash));
        assertFalse(passwordEncoder.matches("user1234", userHash));
        assertFalse(passwordEncoder.matches("", userHash));
    }

    @Test
    void run_inProductie_zetHetWachtwoordVanEenBestaandAdminAccountOpnieuw() {
        // Een admin die vroeger met het publieke wachtwoord werd aangemaakt
        User oudeAdmin = new User("Test", "Admin", "admin@gmail.com", passwordEncoder.encode("admin1234"), "0470000002");
        when(userRepository.findByEmail("admin@gmail.com")).thenReturn(Optional.of(oudeAdmin));
        when(userRepository.findByEmail("user@gmail.com")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("testadmin@test.com")).thenReturn(Optional.empty());

        seeder(true, "geheim-admin-wachtwoord", "").run();

        assertFalse(passwordEncoder.matches("admin1234", oudeAdmin.getPassword()));
        assertTrue(passwordEncoder.matches("geheim-admin-wachtwoord", oudeAdmin.getPassword()));
        verify(userRepository).save(oudeAdmin);
    }

    private DataSeeder seeder(boolean production, String adminPassword, String userPassword) {
        MockEnvironment environment = new MockEnvironment();
        if (production) {
            environment.setActiveProfiles("prod");
        }
        return new DataSeeder(bookRepository, authorRepository, categoryRepository, userRepository,
                passwordEncoder, environment, adminPassword, userPassword);
    }

    // Haalt de drie opgeslagen testaccounts op, per e-mailadres
    private Map<String, User> savedUsers() {
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(3)).save(captor.capture());
        return captor.getAllValues().stream().collect(Collectors.toMap(User::getEmail, Function.identity()));
    }
}
