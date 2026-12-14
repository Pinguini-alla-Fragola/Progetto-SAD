/**
 * Kernel condiviso del registro delle operazioni: il catalogo dei gruppi ({@link GruppoOperazioni}), la descrizione
 * di un comando tracciato ({@link OperazioneTracciata}), la porta con cui ogni modulo dichiara i propri comandi
 * ({@link OperazioniTracciate}), la forma delle risorse annotate ({@link FormaRisorsa}) e la porta del filtro che li annota ({@link RegistrazioneOperazioni}).
 *
 * <p>Sta in {@code shared} e non in un {@code registro.api} per evitare un ciclo: il registro usa {@code utenze.api},
 * quindi i moduli non possono dipendere da un'api del registro. Ogni modulo vi dichiara le proprie operazioni; il
 * package non dipende da altro codice del progetto (regola in {@code ArchitetturaModuliTest}).
 * {@link GruppoOperazioni} è l'unico elenco dei moduli ammesso in {@code shared}: un nuovo gruppo si aggiunge qui.</p>
 */
package it.unina.picus.shared.operazioni;
