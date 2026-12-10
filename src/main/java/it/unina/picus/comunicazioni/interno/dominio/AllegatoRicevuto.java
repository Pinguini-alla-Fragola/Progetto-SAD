package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * File allegato dal Banco, così come è arrivato, prima dei controlli.
 * L'uguaglianza comprende il nome e i byte del file.
 *
 * <p>Il contenuto si copia una sola volta, quando il file entra nel modulo. Dentro il dominio i controlli e la
 * preparazione dell'allegato da salvare leggono lo stesso array senza copiarlo (vedi
 * {@link #contenutoCondiviso()}); chi sta fuori dal dominio riceve sempre una copia.
 */
public final class AllegatoRicevuto {

    private final String nomeFile;
    private final byte[] contenuto;
    /** Tipo riconosciuto dal contenuto, calcolato alla prima richiesta: il contenuto non cambia. */
    private TipoAllegato riconosciuto;
    /** Se il riconoscimento è già stato fatto: un contenuto non ammesso lascia {@link #riconosciuto} vuoto. */
    private boolean riconoscimentoFatto;

    /**
     * @param nomeFile nome del file, già ripulito dal percorso
     * @param contenuto contenuto del file, copiato
     */
    public AllegatoRicevuto(String nomeFile, byte[] contenuto) {
        this.nomeFile = nomeFile;
        this.contenuto = Objects.requireNonNull(contenuto, "contenuto").clone();
    }

    private AllegatoRicevuto(AllegatoRicevuto origine, String nomeFile) {
        this.nomeFile = nomeFile;
        this.contenuto = origine.contenuto;
        this.riconosciuto = origine.riconosciuto;
        this.riconoscimentoFatto = origine.riconoscimentoFatto;
    }

    /**
     * Lo stesso file con un altro nome, senza copiarne il contenuto.
     *
     * @param nomeFile nuovo nome del file
     * @return allegato con il nome indicato e lo stesso contenuto
     */
    public AllegatoRicevuto conNomeFile(String nomeFile) {
        return new AllegatoRicevuto(this, nomeFile);
    }

    public String nomeFile() {
        return nomeFile;
    }

    /** Copia del contenuto del file. */
    public byte[] contenuto() {
        return contenuto.clone();
    }

    /**
     * Il contenuto senza copia, per i soli controlli del dominio: chi lo riceve lo legge e non lo modifica.
     *
     * @return array interno del file
     */
    byte[] contenutoCondiviso() {
        return contenuto;
    }

    /**
     * Tipo riconosciuto dal contenuto ({@link TipoAllegato#riconosci}), una sola volta per file: la regola e il
     * servizio che prepara l'allegato da salvare lo chiedono entrambi, e per un testo il riconoscimento legge tutto il
     * file.
     *
     * @return il tipo riconosciuto, oppure vuoto se il contenuto non è di un tipo ammesso
     */
    Optional<TipoAllegato> tipoRiconosciuto() {
        if (!riconoscimentoFatto) {
            riconosciuto = TipoAllegato.riconosci(contenuto).orElse(null);
            riconoscimentoFatto = true;
        }
        return Optional.ofNullable(riconosciuto);
    }

    /** Dimensione in byte, senza copiare il contenuto. */
    public int dimensione() {
        return contenuto.length;
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof AllegatoRicevuto allegato && Objects.equals(nomeFile, allegato.nomeFile)
                && Arrays.equals(contenuto, allegato.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(nomeFile, Arrays.hashCode(contenuto));
    }

    /** Riporta il nome e la dimensione del file. */
    @Override
    public String toString() {
        return "AllegatoRicevuto[nomeFile=" + nomeFile + ", dimensioneByte=" + contenuto.length + "]";
    }
}
