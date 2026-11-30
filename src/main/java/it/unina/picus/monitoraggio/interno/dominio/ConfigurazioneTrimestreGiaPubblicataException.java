package it.unina.picus.monitoraggio.interno.dominio;

public final class ConfigurazioneTrimestreGiaPubblicataException extends IllegalStateException {
    public ConfigurazioneTrimestreGiaPubblicataException() {
        super("Il trimestre è già associato a una versione delle categorie");
    }
}
