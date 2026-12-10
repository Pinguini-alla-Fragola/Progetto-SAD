/**
 * Componenti condivisi da tutti i moduli, senza dipendenze da alcuno di essi.
 *
 * <p>Ci entrano solo:</p>
 * <ul>
 *   <li>infrastruttura tecnica: JSON, errori delle API, elenchi paginati, tempo, invio delle email,
 *       risorse statiche;</li>
 *   <li>sicurezza web: la catena di Spring Security e i punti di estensione dei moduli ({@link RegoleHttpModulo},
 *       {@link AccessiImpostazioniBanco}, {@link ConnessioniEsterne});</li>
 *   <li>porte implementate da un modulo e usate dalla sicurezza, come {@link SbloccoImpostazioni} e
 *       {@link ControlloSessione};</li>
 *   <li>il kernel condiviso del registro delle operazioni, nel sottopackage {@code operazioni}.</li>
 * </ul>
 *
 * <p>Nessun concetto di un solo modulo: se serve a un modulo soltanto, sta in quel modulo, anche quando qui
 * «funzionerebbe». {@code shared} non conosce gli URL dei moduli (regole in {@code ArchitetturaModuliTest}).</p>
 */
package it.unina.picus.shared;
