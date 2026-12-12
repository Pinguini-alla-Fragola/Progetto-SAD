package it.unina.picus.richieste.interno.dominio;

import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Preferenze organizzative di una proposta di appuntamento, facoltative, come arrivano alla registrazione.
 *
 * <p>Scritte dalla parte valgono le regole di sempre: testo semplice fino a {@value #LUNGHEZZA_MASSIMA} caratteri,
 * senza identificativi delle persone assistite. Da oscurare se ne controlla solo la forma, perché nomi e recapiti
 * diventeranno segnaposto. Oscurate contengono già i segnaposto, come {@code [Persona 1]}, e non si ricontrollano:
 * la forma è stata verificata sul testo scritto e i segnaposto possono superare il limite.</p>
 */
public final class PreferenzeProposta {
    /** Lunghezza massima delle preferenze scritte. */
    static final int LUNGHEZZA_MASSIMA = ValidazioneProposta.LUNGHEZZA_MASSIMA;
    private static final String CAMPO = "preferenze";
    private static final String FORMA = "Indica le preferenze in testo semplice, fino a " + LUNGHEZZA_MASSIMA
            + " caratteri";
    private static final String IDENTIFICATIVI = "Togli email, telefoni, codici fiscali e IBAN: le preferenze non"
            + " riguardano le persone assistite";

    private final String testo;
    private final Controllo controllo;

    private PreferenzeProposta(String testo, Controllo controllo) {
        this.testo = testo;
        this.controllo = controllo;
    }

    /**
     * Preferenze come le ha scritte la parte, da registrare in chiaro.
     *
     * @param testo preferenze ricevute, anche vuote o {@code null}
     * @return preferenze controllate nella forma e negli identificativi
     */
    public static PreferenzeProposta scritte(String testo) {
        return new PreferenzeProposta(testo, Controllo.FORMA_E_IDENTIFICATIVI);
    }

    /**
     * Preferenze che passeranno dall'oscuramento: prima del riconoscimento se ne controlla solo la forma.
     *
     * @param testo preferenze ricevute, anche vuote o {@code null}
     * @return preferenze controllate nella sola forma
     */
    public static PreferenzeProposta daOscurare(String testo) {
        return new PreferenzeProposta(testo, Controllo.FORMA);
    }

    /**
     * Oscura le preferenze scritte. La forma si controlla prima: un testo non valido non arriva all'oscuramento.
     *
     * @param scritte preferenze ricevute
     * @param oscuramento sostituzione dei dati personali con segnaposto
     * @return preferenze oscurate; quelle vuote restano vuote senza chiamare l'oscuramento
     * @throws DatiRichiestaNonValidiException se le preferenze non sono testo semplice o superano il limite
     */
    public static PreferenzeProposta oscurate(String scritte, UnaryOperator<String> oscuramento) {
        String pulite = pulite(scritte);
        if (pulite == null) {
            return scritte(null);
        }
        if (!formaValida(pulite)) {
            throw new DatiRichiestaNonValidiException(Map.of(CAMPO, FORMA));
        }
        return new PreferenzeProposta(Objects.requireNonNull(oscuramento.apply(pulite)), Controllo.NESSUNO);
    }

    /**
     * Dice se mancano: senza preferenze l'oscuramento non serve.
     *
     * @return {@code true} se sono assenti o solo spazi
     */
    public boolean vuote() {
        return pulite(testo) == null;
    }

    /**
     * Controlla le preferenze insieme agli altri campi della proposta: quelle oscurate o assenti non hanno errori.
     *
     * @param errori errori dei campi, a cui si aggiunge quello delle preferenze
     */
    void controlla(Map<String, String> errori) {
        String pulite = pulite(testo);
        if (pulite == null || controllo == Controllo.NESSUNO) {
            return;
        }
        if (!formaValida(pulite)) {
            errori.put(CAMPO, FORMA);
        } else if (controllo == Controllo.FORMA_E_IDENTIFICATIVI
                && FormatiIdentificativi.contieneIdentificativi(pulite)) {
            errori.put(CAMPO, IDENTIFICATIVI);
        }
    }

    /**
     * Testo da registrare, senza spazi ai bordi; vale solo se {@link #controlla} non ha trovato errori.
     *
     * @return testo da salvare, {@code null} se non indicate
     */
    String daRegistrare() {
        return pulite(testo);
    }

    private static String pulite(String testo) {
        String pulito = testo == null ? "" : testo.strip();
        return pulito.isEmpty() ? null : pulito;
    }

    private static boolean formaValida(String pulite) {
        return pulite.length() <= LUNGHEZZA_MASSIMA
                && !Testo.contieneCaratteriDiControllo(pulite, Impaginazione.AMMESSA);
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof PreferenzeProposta preferenze && Objects.equals(testo, preferenze.testo)
                && controllo == preferenze.controllo;
    }

    @Override
    public int hashCode() {
        return Objects.hash(testo, controllo);
    }

    /** Non riporta il testo: le preferenze scritte possono contenere dati personali. */
    @Override
    public String toString() {
        return "PreferenzeProposta[" + (vuote() ? "assenti" : controllo.descrizione) + "]";
    }

    /** Controlli da fare alla registrazione. */
    private enum Controllo {
        FORMA_E_IDENTIFICATIVI("scritte"),
        FORMA("da oscurare"),
        NESSUNO("oscurate");

        private final String descrizione;

        Controllo(String descrizione) {
            this.descrizione = descrizione;
        }
    }
}
