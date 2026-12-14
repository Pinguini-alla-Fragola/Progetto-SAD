/**
 * Chiamate interne tra PICUS e i servizi estratti (per primo la Rendicontazione), con token JWT EdDSA (Ed25519) di
 * 60 secondi.
 *
 * <p>Verso i servizi PICUS firma con la propria chiave ({@link it.unina.picus.shared.interno.TokenInterni}) e
 * ne espone la chiave pubblica; dai servizi accetta solo token firmati con la chiave pubblica configurata del
 * servizio ({@link it.unina.picus.shared.interno.VerificaTokenServizi}). La firma usa il provider Ed25519 del JDK;
 * Nimbus JOSE + JWT serve solo per il formato dei token e delle chiavi. Il lato web (catena di sicurezza di
 * {@code /interno/**} e JWKS) sta in {@code shared.servizi}: qui niente dipendenze dal web.</p>
 */
package it.unina.picus.shared.interno;
