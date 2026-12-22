package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.Map;
import java.util.Set;

import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.utenze.api.RuoloUtente;

/** Definizione comune degli strumenti di lettura e di azione: nome, titolo, descrizione, argomenti e ruoli. */
abstract class StrumentoBase implements StrumentoAssistente {

    private final String nome;
    private final String titolo;
    private final String descrizione;
    private final Map<String, Object> schema;
    private final Set<RuoloUtente> ruoli;

    StrumentoBase(String nome, String titolo, String descrizione, SchemaArgomenti schema, Set<RuoloUtente> ruoli) {
        this.nome = nome;
        this.titolo = titolo;
        this.descrizione = descrizione;
        this.schema = schema.mappa();
        this.ruoli = Set.copyOf(ruoli);
    }

    @Override
    public final String nome() {
        return nome;
    }

    @Override
    public final String titolo() {
        return titolo;
    }

    @Override
    public final String descrizione() {
        return descrizione;
    }

    @Override
    public final Map<String, Object> schemaArgomenti() {
        return schema;
    }

    @Override
    public final Set<RuoloUtente> ruoli() {
        return ruoli;
    }
}
