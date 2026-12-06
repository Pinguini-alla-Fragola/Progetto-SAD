package it.unina.picus.utenze.interno.dominio;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Set;

import it.unina.picus.shared.Errori;
import it.unina.picus.utenze.interno.dominio.CoerenzaCodiceFiscale.Parte;

/**
 * Controlla data e luogo di nascita, sesso anagrafico e la loro coerenza con nome, cognome e codice fiscale. Il sesso
 * serve solo a questo confronto. La verifica di attribuzione presso l'Anagrafe tributaria è fuori perimetro.
 */
public final class RegolaCoerenzaAnagrafica implements RegolaDatiOperatore {

    private static final int ANNO_MINIMO = 1900;

    private final CatalogoLuoghiNascita catalogo;

    public RegolaCoerenzaAnagrafica(CatalogoLuoghiNascita catalogo) {
        this.catalogo = catalogo;
    }

    @Override
    public void verifica(DatiOperatore dati, Errori errori) {
        LocalDate data = data(dati, errori);
        boolean luogoNoto = luogoNoto(dati, errori);
        boolean sessoNoto = "M".equals(dati.sesso()) || "F".equals(dati.sesso());
        if (!sessoNoto) {
            errori.aggiungi(CampoOperatore.SESSO, "Indica il sesso anagrafico, M o F");
        }
        boolean verificabile = data != null && luogoNoto && sessoNoto && dati.nome() != null
                && dati.cognome() != null && CodiceFiscale.valido(dati.codiceFiscale());
        if (verificabile) {
            segnalaDiscordanze(dati, data, errori);
        }
    }

    private static LocalDate data(DatiOperatore dati, Errori errori) {
        if (dati.dataNascita() == null) {
            errori.aggiungi(CampoOperatore.DATA_NASCITA, "Inserisci la data di nascita");
            return null;
        }
        try {
            LocalDate data = LocalDate.parse(dati.dataNascita());
            if (data.getYear() < ANNO_MINIMO || data.isAfter(LocalDate.now())) {
                errori.aggiungi(CampoOperatore.DATA_NASCITA, "Inserisci una data di nascita plausibile");
                return null;
            }
            return data;
        } catch (DateTimeException e) {
            errori.aggiungi(CampoOperatore.DATA_NASCITA, "Inserisci la data nel formato AAAA-MM-GG");
            return null;
        }
    }

    private boolean luogoNoto(DatiOperatore dati, Errori errori) {
        if (dati.luogoNascitaCodice() == null) {
            errori.aggiungi(CampoOperatore.LUOGO_NASCITA, "Seleziona il luogo di nascita");
            return false;
        }
        if (catalogo.perCodice(dati.luogoNascitaCodice()).isEmpty()) {
            errori.aggiungi(CampoOperatore.LUOGO_NASCITA, "Il luogo di nascita non è nel catalogo ufficiale");
            return false;
        }
        return true;
    }

    private void segnalaDiscordanze(DatiOperatore dati, LocalDate data, Errori errori) {
        Set<Parte> discordanze = CoerenzaCodiceFiscale.discordanze(dati.codiceFiscale(), dati.nome(),
                dati.cognome(), data, "F".equals(dati.sesso()), dati.luogoNascitaCodice());
        for (Parte parte : discordanze) {
            switch (parte) {
                case COGNOME -> errori.aggiungi(CampoOperatore.COGNOME, "Il cognome non corrisponde al codice fiscale");
                case NOME -> errori.aggiungi(CampoOperatore.NOME, "Il nome non corrisponde al codice fiscale");
                case DATA_NASCITA -> errori.aggiungi(CampoOperatore.DATA_NASCITA,
                        "La data di nascita non corrisponde al codice fiscale");
                case SESSO -> errori.aggiungi(CampoOperatore.SESSO, "Il sesso non corrisponde al codice fiscale");
                case LUOGO_NASCITA -> errori.aggiungi(CampoOperatore.LUOGO_NASCITA, messaggioLuogo(dati));
            }
        }
    }

    /** Distingue un luogo diverso da un codice del luogo che il catalogo non sa risolvere. */
    private String messaggioLuogo(DatiOperatore dati) {
        String codiceNelCodice = CoerenzaCodiceFiscale.luogoNelCodice(dati.codiceFiscale());
        return catalogo.perCodice(codiceNelCodice).isPresent()
                ? "Il luogo di nascita non corrisponde al codice fiscale"
                : "Il luogo indicato nel codice fiscale non è nel catalogo ufficiale";
    }
}
