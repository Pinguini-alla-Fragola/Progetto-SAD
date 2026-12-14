/**
 * Lato web delle chiamate interne tra PICUS e i servizi estratti: la catena di sicurezza separata di
 * {@code /interno/**} (solo token di servizio, niente sessione né CSRF) e la chiave pubblica di PICUS su
 * {@code /interno/jwks.json}. Chiavi, firma e verifica dei token stanno in {@code shared.interno}, che non dipende
 * dal web.
 */
package it.unina.picus.shared.servizi;
