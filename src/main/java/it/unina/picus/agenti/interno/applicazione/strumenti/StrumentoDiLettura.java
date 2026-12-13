package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.Map;
import java.util.Set;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Base degli strumenti di sola lettura: nome, titolo, descrizione, argomenti e ruoli fissati nel codice, così un testo
 * letto in PICUS non può cambiare quello che l'assistente crede di poter fare.
 */
abstract class StrumentoDiLettura implements StrumentoAssistente {

    /** Elementi per pagina negli elenchi. */
    static final int PER_PAGINA = 20;
    /** Argomento della pagina, da 1. */
    static final String PAGINA = "pagina";

    private static final String ORDINE = "ordine";
    private static final List<String> ORDINI = List.of("piu_recenti", "piu_vecchie");

    private final String nome;
    private final String titolo;
    private final String descrizione;
    private final Map<String, Object> schema;
    private final Set<RuoloUtente> ruoli;

    StrumentoDiLettura(String nome, String titolo, String descrizione, SchemaArgomenti schema,
            Set<RuoloUtente> ruoli) {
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
    public final Ambito ambito() {
        return Ambito.LETTURA;
    }

    @Override
    public final Set<RuoloUtente> ruoli() {
        return ruoli;
    }

    /** Aggiunge allo schema l'argomento della pagina. */
    static SchemaArgomenti conPagina(SchemaArgomenti schema) {
        return schema.intero(PAGINA, "Pagina da leggere, da 1; ogni pagina ha " + PER_PAGINA + " elementi.", 1,
                Paginazione.PAGINA_MASSIMA);
    }

    /** Converte il numero di pagina esposto dallo strumento, da 1, nell'indice interno da 0. */
    static Paginazione leggiPaginazione(ArgomentiStrumento argomenti) {
        return new Paginazione(argomenti.intero(PAGINA, 1, Paginazione.PAGINA_MASSIMA, 1) - 1, PER_PAGINA);
    }

    /** Espone le stesse scelte che il lettore accetta, indicando il valore predefinito. */
    static SchemaArgomenti conOrdine(SchemaArgomenti schema, boolean recenti) {
        var valori = recenti ? ORDINI : ORDINI.reversed();
        return schema.scelta(ORDINE, valori.getFirst() + " (predefinito) o " + valori.getLast() + ".", valori, false);
    }

    static boolean piuRecenti(ArgomentiStrumento argomenti, boolean predefinito) {
        return argomenti.scelta(ORDINE, Set.copyOf(ORDINI)).map(ORDINI.getFirst()::equals).orElse(predefinito);
    }
}
