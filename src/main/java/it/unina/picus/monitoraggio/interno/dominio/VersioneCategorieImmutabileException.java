package it.unina.picus.monitoraggio.interno.dominio;

public final class VersioneCategorieImmutabileException extends IllegalStateException {
    public VersioneCategorieImmutabileException() {
        super("La versione di categorie pubblicata o storica è immutabile");
    }
}
