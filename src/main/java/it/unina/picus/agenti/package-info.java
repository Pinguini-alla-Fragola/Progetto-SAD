/**
 * Assistenti AI collegati con il Model Context Protocol (ADR-022). PICUS fa da server di autorizzazione OAuth 2.1 per i
 * client degli assistenti e risponde su {@code /mcp} con strumenti scelti per ruolo, che usano solo le {@code api} degli
 * altri moduli. Il Banco accende gli assistenti per ruolo e ammette i domini dei client dalle impostazioni sbloccate;
 * ogni account vede e scollega i propri assistenti. Nessuno strumento restituisce dati personali degli utenti.
 */
package it.unina.picus.agenti;
