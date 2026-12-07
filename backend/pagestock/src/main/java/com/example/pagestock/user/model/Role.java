package com.example.pagestock.user.model;

/**
 * Rol van een {@link User}, die bepaalt welke endpoints hij of zij mag gebruiken.
 * <p>
 * Spring Security zet de rol om naar de autoriteit {@code ROLE_<naam>}
 * (bv. {@code ROLE_ADMIN}), waarop {@code hasRole("ADMIN")} in {@code SecurityConfig} controleert.
 */
public enum Role {
    /** Gewone klant: kan boeken reserveren, eigen reservaties annuleren en reviews schrijven. */
    USER,
    /**
     * Beheerder: beheert de catalogus, ziet alle openstaande reservaties en bevestigt ophalingen.
     * Mag ook elke reservatie annuleren en elke review verwijderen.
     */
    ADMIN,
    /**
     * Beheerder met alleen leesrechten, voor het testaccount {@code testadmin@test.com}: ziet alles
     * wat een {@link #ADMIN} ziet (ook het adminpaneel), maar mag niets wijzigen. Elke request die
     * geen {@code GET} is, wordt door {@code SecurityConfig} geweigerd met {@code 403 Forbidden}.
     */
    READONLY_ADMIN
}
