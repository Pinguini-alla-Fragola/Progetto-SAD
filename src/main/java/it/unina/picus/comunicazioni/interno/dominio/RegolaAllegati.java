package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Objects;
import java.util.Optional;

import it.unina.picus.shared.Errori;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Controlla gli allegati: al massimo {@value #MASSIMO_ALLEGATI} file, ciascuno non vuoto e non più grande di
 * {@value #DIMENSIONE_MASSIMA_MB} MB, con un nome valido e di un tipo ammesso, riconosciuto dal contenuto e
 * coerente con l'estensione, e integro: un file troncato o rovinato non si può aprire e viene rifiutato.
 */
public final class RegolaAllegati implements RegolaComunicazione {

    public static final int MASSIMO_ALLEGATI = 5;
    public static final int DIMENSIONE_MASSIMA_MB = 5;
    /** Deve coincidere con {@code spring.servlet.multipart.max-file-size}, che ferma i file prima delle regole. */
    public static final int DIMENSIONE_MASSIMA_BYTE = DIMENSIONE_MASSIMA_MB * 1024 * 1024;
    public static final String MESSAGGIO_TROPPI_ALLEGATI =
            "Si possono allegare al massimo " + MASSIMO_ALLEGATI + " file";
    public static final String MESSAGGIO_ALLEGATO_TROPPO_GRANDE =
            "Ogni allegato può pesare al massimo " + DIMENSIONE_MASSIMA_MB + " MB";
    static final int LUNGHEZZA_MAX_NOME = 200;

    private final VerificaStrutturaAllegato struttura;

    /**
     * Crea la regola.
     *
     * @param struttura controllo dei PDF e delle immagini, che richiede librerie esterne al dominio
     */
    public RegolaAllegati(VerificaStrutturaAllegato struttura) {
        this.struttura = Objects.requireNonNull(struttura, "struttura");
    }

    @Override
    public void verifica(BozzaComunicazione bozza, Errori errori) {
        if (bozza.allegati().size() > MASSIMO_ALLEGATI) {
            errori.aggiungi(CampoComunicazione.ALLEGATI, MESSAGGIO_TROPPI_ALLEGATI);
            return;
        }
        bozza.allegati().stream().map(this::problema).flatMap(Optional::stream).findFirst()
                .ifPresent(problema -> errori.aggiungi(CampoComunicazione.ALLEGATI, problema));
    }

    /**
     * Riconosce il tipo dal contenuto, senza copiarlo, e lo accetta solo se è coerente con l'estensione del nome.
     * Un file senza la firma di un formato binario è riconosciuto come testo solo se è testo semplice.
     *
     * @param allegato file ricevuto
     * @return il tipo ammesso, oppure vuoto se il file non è di un tipo ammesso
     */
    public static Optional<TipoAllegato> tipoAmmesso(AllegatoRicevuto allegato) {
        return TipoAllegato.riconosci(allegato.contenutoCondiviso())
                .filter(riconosciuto -> riconosciuto.ammette(allegato.nomeFile()));
    }

    private Optional<String> problema(AllegatoRicevuto allegato) {
        if (!nomeValido(allegato.nomeFile())) {
            return Optional.of("Il nome di un allegato non è valido");
        }
        if (allegato.dimensione() == 0) {
            return Optional.of("Un allegato è vuoto");
        }
        if (allegato.dimensione() > DIMENSIONE_MASSIMA_BYTE) {
            return Optional.of(MESSAGGIO_ALLEGATO_TROPPO_GRANDE);
        }
        Optional<TipoAllegato> tipo = tipoAmmesso(allegato);
        if (tipo.isEmpty()) {
            return Optional.of("Si possono allegare solo PDF, immagini PNG o JPEG e file di testo");
        }
        // Il controllo più costoso per ultimo, solo su un file già riconosciuto e della dimensione giusta. Il testo
        // è già stato controllato per intero mentre lo si riconosceva.
        return tipo.get() == TipoAllegato.TESTO || struttura.integro(tipo.get(), allegato.contenutoCondiviso())
                ? Optional.empty()
                : Optional.of("Un allegato è danneggiato o incompleto e non si può aprire");
    }

    private static boolean nomeValido(String nome) {
        return nome != null && !nome.isBlank() && nome.length() <= LUNGHEZZA_MAX_NOME
                && !nome.equals(".") && !nome.equals("..")
                && !Testo.contieneCaratteriDiControllo(nome, Impaginazione.VIETATA)
                && nome.indexOf('/') < 0 && nome.indexOf('\\') < 0;
    }
}
