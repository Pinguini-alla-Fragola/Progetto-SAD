package it.unina.picus.utenze.interno.dominio;

import java.util.List;
import java.util.Optional;

/** Elenco ufficiale dei luoghi di nascita, con i comuni storici e gli Stati esteri. */
public interface CatalogoLuoghiNascita {

    /**
     * @param codice codice catastale in maiuscolo
     * @return il luogo, se il codice è nel catalogo
     */
    Optional<LuogoNascita> perCodice(String codice);

    /**
     * Cerca per nome, senza distinguere maiuscole e accenti. Prima i nomi che iniziano con il testo.
     *
     * @param testo parte del nome
     * @param massimo numero massimo di risultati
     * @return i luoghi trovati, ciascuno una sola volta
     */
    List<LuogoNascita> cerca(String testo, int massimo);
}
