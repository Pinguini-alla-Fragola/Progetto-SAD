/**
 * Eventi che PICUS pubblica verso gli altri servizi, con il pattern transactional outbox.
 *
 * <p>Un modulo scrive l'evento con {@link it.unina.picus.shared.eventi.OutboxEventi} nella stessa transazione che
 * cambia i suoi dati; il relay lo pubblica sul broker (RabbitMQ, exchange {@value
 * it.unina.picus.shared.eventi.ConfigurazioneBroker#EXCHANGE}) dopo il commit, in ordine di sequenza e con la conferma
 * del broker. Il broker si attiva solo con {@code picus.broker.url}: senza, PICUS funziona come prima e le righe
 * restano nell'outbox. Nessuna dipendenza dai moduli: il contenuto degli eventi lo decide chi li scrive.</p>
 */
package it.unina.picus.shared.eventi;
