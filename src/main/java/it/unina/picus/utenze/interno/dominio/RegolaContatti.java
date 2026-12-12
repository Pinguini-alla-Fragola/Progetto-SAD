package it.unina.picus.utenze.interno.dominio;

import java.util.regex.Pattern;

import it.unina.picus.shared.Errori;

/** Controlla l'email e, se indicato, il telefono. */
public final class RegolaContatti implements RegolaDatiOperatore {

    /** Solo cifre e spazi, con un "+" facoltativo all'inizio. */
    private static final Pattern TELEFONO = Pattern.compile("^\\+?[0-9][0-9 ]{5,19}$");

    @Override
    public void verifica(DatiOperatore dati, Errori errori) {
        if (!FormatoEmail.haFormatoBase(dati.email())) {
            errori.aggiungi(CampoOperatore.EMAIL, "Inserisci un'email valida");
        }
        if (dati.telefono() != null && !TELEFONO.matcher(dati.telefono()).matches()) {
            errori.aggiungi(CampoOperatore.TELEFONO, "Inserisci un numero di telefono valido");
        }
    }
}
