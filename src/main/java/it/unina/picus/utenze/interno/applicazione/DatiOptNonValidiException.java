package it.unina.picus.utenze.interno.applicazione;

import java.util.Map;

import it.unina.picus.utenze.interno.dominio.ErroreDiCampo;

public class DatiOptNonValidiException extends RuntimeException implements ErroreDiCampo {
    private final String campo;

    public DatiOptNonValidiException(String campo, String messaggio) {
        super(messaggio);
        this.campo = campo;
    }

    public String getCampo() {
        return campo;
    }

    @Override
    public Map<String, String> campi() {
        return Map.of(campo, getMessage());
    }
}