package com.example.pagestock.config;

import com.example.pagestock.security.JwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Beveiligingsconfiguratie van de API, gebaseerd op JWT-tokens zonder sessies.
 * <p>
 * Toegangsregels (de eerste regel die past, wint):
 * <ul>
 *   <li>{@code /auth/**} en {@code /error}: publiek.</li>
 *   <li>{@code GET} op {@code /books/**}, {@code /authors/**} en {@code /categories/**}: publiek
 *       (ook de reviews van een boek).</li>
 *   <li>{@code POST /books/{isbn}/reviews} en {@code DELETE /books/reviews/{id}}: {@code USER} en
 *       {@code ADMIN}.</li>
 *   <li>Alle andere requests op {@code /books/**}, {@code /authors/**}, {@code /categories/**},
 *       plus {@code /reservations/{id}/pickup}: alleen {@code ADMIN}.</li>
 *   <li>{@code GET /reservations}: {@code ADMIN} en {@code READONLY_ADMIN}.</li>
 *   <li>Andere {@code GET}-requests: elke ingelogde gebruiker.</li>
 *   <li>Al de rest (schrijfacties zoals {@code POST /reservations}): {@code USER} en {@code ADMIN}.</li>
 * </ul>
 * Zo krijgt {@code READONLY_ADMIN} op elke schrijfactie ({@code POST}, {@code PUT}, {@code PATCH},
 * {@code DELETE}, behalve op {@code /auth/**}) een {@code 403}: hij kan alles bekijken, maar niets
 * wijzigen.
 * <p>
 * Zonder geldig token volgt {@code 401 Unauthorized}; met een token maar zonder de juiste rol
 * {@code 403 Forbidden}.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    // Bean 1: het hulpmiddel dat wachtwoorden hasht.
    // Spring roept deze methode één keer op bij het opstarten en bewaart het resultaat.
    // Elke klasse die een PasswordEncoder in haar constructor vraagt
    // (bv. UserService) krijgt dit object van Spring. Dat is IoC.
    /**
     * @return de {@link BCryptPasswordEncoder} waarmee wachtwoorden worden gehasht en vergeleken
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // Bean 2: de filterketen, dus de regels die elke request moet
    // doorlopen VOORDAT hij bij een controller aankomt.
    // Spring geeft ons een HttpSecurity-object (een "regelbouwer"),
    // wij configureren het, en build() maakt de uiteindelijke keten.
    // De filter wordt door Spring geïnjecteerd als parameter van deze @Bean-methode.
    /**
     * Bouwt de filterketen: CSRF uit (niet nodig zonder cookies), geen sessies, de toegangsregels
     * uit de klassebeschrijving, {@code 401} bij ontbrekende authenticatie, en de JWT-filter vóór
     * de standaard login-filter.
     *
     * @param http                    de builder van Spring Security
     * @param jwtAuthenticationFilter filter die het JWT-token uit de header leest en controleert
     * @return de geconfigureerde filterketen
     * @throws Exception als de configuratie niet kan worden opgebouwd
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtAuthenticationFilter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/auth/**", "/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/books/**", "/authors/**", "/categories/**").permitAll()

                        // Niet authenticated(): READONLY_ADMIN is ook ingelogd, maar mag niets schrijven
                        .requestMatchers(HttpMethod.POST, "/books/*/reviews").hasAnyRole("USER", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/books/reviews/*").hasAnyRole("USER", "ADMIN")
                        // Alle ANDERE methodes (POST, PUT, DELETE) op de catalogus: alleen ADMIN.
                        // hasRole("ADMIN") zoekt naar de autoriteit "ROLE_ADMIN".
                        .requestMatchers("/books/**", "/authors/**", "/categories/**", "/reservations/*/pickup").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/reservations").hasAnyRole("ADMIN", "READONLY_ADMIN")
                        // Lezen (bv. GET /reservations/me): elke ingelogde gebruiker
                        .requestMatchers(HttpMethod.GET, "/**").authenticated()
                        // Schrijven (bv. POST /reservations): iedereen behalve READONLY_ADMIN
                        .anyRequest().hasAnyRole("USER", "ADMIN"))

                // Zonder httpBasic geeft Spring standaard 403 als er geen token is.
                // We willen 401 ("wie ben je?") en geen 403 ("ik weet wie je bent, maar het mag niet").
                .exceptionHandling(exceptions ->
                        exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))

                // Onze JWT-filter loopt VOOR de standaardfilter die met gebruikersnaam/wachtwoord werkt,
                // zodat de gebruiker al gekend is wanneer de toegangsregels gecontroleerd worden.
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    // De AuthenticationManager controleert e-mail + wachtwoord.
    // Spring bouwt hem zelf met onze CustomUserDetailsService en onze PasswordEncoder;
    // wij maken hem alleen beschikbaar als bean, zodat UserService hem kan gebruiken.
    /**
     * @param config de authenticatieconfiguratie die Spring zelf opbouwt
     * @return de {@link AuthenticationManager} die e-mailadres en wachtwoord controleert bij het inloggen
     * @throws Exception als de manager niet kan worden opgehaald
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }



}