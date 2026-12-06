package it.unina.picus.utenze.interno.applicazione;

import java.util.List;

/**
 * Richiesta del Banco di creare un Operatore, con i campi così come arrivano dal modulo. La data è nel formato
 * {@code AAAA-MM-GG}, il luogo è il codice catastale del catalogo e il sesso anagrafico è {@code M} o {@code F}.
 */
public record ComandoCreaOperatore(String nome, String cognome, String codiceFiscale, String dataNascita,
        String luogoNascitaCodice, String sesso, String email, String telefono, String comuneCodice,
        String tipologia, List<Long> misure, boolean centroPicus) {

    /** Richiesta senza dati di nascita: la verifica anagrafica li segnala mancanti. */
    public ComandoCreaOperatore(String nome, String cognome, String codiceFiscale, String email, String telefono,
            String comuneCodice, String tipologia, List<Long> misure, boolean centroPicus) {
        this(nome, cognome, codiceFiscale, null, null, null, email, telefono, comuneCodice, tipologia, misure,
                centroPicus);
    }
}
