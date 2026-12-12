/**
 * Rendicontazione remota: PICUS come porta d'ingresso del servizio della rendicontazione. Con l'interruttore
 * {@code picus.rendicontazione.remota} acceso inoltra le API del monitoraggio al servizio, con l'utente presentato da
 * un token interno, e riceve dalla coda {@code picus.rendicontazione} gli eventi del servizio, che diventano notifiche
 * del Banco e segnali per i browser. Con l'interruttore spento risponde il modulo monitoraggio locale.
 */
package it.unina.picus.rendicontazioneremota;
