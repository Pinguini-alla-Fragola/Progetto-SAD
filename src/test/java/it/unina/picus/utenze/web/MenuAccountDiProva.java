package it.unina.picus.utenze.web;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Supporto dei test della #381: account di prova per ruolo, lettura del menu dell'account da una pagina resa e
 * osservazione della scelta di tema e aspetto salvata.
 *
 * Raccoglie in un solo posto gli aiuti usati da MenuAccountTemplateTest, MenuAccountIntegrazioneTest e
 * MenuAccountBlackBoxTest, così i nomi di prova, le iniziali attese e il modo di leggere il pannello restano
 * uguali in tutte le classi.
 */
final class MenuAccountDiProva {

    private MenuAccountDiProva() {
    }

    /** Account di prova del ruolo, con il nome restituito da {@link #nome(RuoloUtente)}. */
    static UUID account(DatiSintetici dati, RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> dati.banco(nome(ruolo));
            case OPT -> dati.opt(nome(ruolo), "napoli");
            case OPERATORE -> dati.operatore(nome(ruolo), "INTERNO_BANCO", "napoli", false, dati.misura("M01"));
        };
    }

    static String nome(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco Napoli";
            case OPT -> "OPT Aurora";
            case OPERATORE -> "Mario Bianchi";
        };
    }

    /** Iniziali attese nel cerchio per l'account di {@link #account(DatiSintetici, RuoloUtente)}. */
    static String iniziali(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "BN";
            case OPT -> "OA";
            case OPERATORE -> "MB";
        };
    }

    /** Nome del ruolo come lo mostra il menu sotto il nome dell'account. */
    static String nomeRuolo(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco";
            case OPT -> "Organizzazione partner";
            case OPERATORE -> "Operatore";
        };
    }

    /** Voce personale prevista dalla story: Impostazioni per il Banco, Profilo per OPT e Operatore. */
    static String vocePersonale(RuoloUtente ruolo) {
        return ruolo == RuoloUtente.BANCO ? "Impostazioni" : "Profilo";
    }

    static String dashboard(RuoloUtente ruolo) {
        return "/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
    }

    /** Corpo JSON della richiesta di tema e aspetto. */
    static String coppia(String tema, String aspetto) {
        return "{\"tema\": \"" + tema + "\", \"aspetto\": \"" + aspetto + "\"}";
    }

    /** Pagina HTML resa per la sessione, che deve rispondere 200. */
    static DocumentoHtml pagina(SessioneDiProva sessione, String percorso) throws Exception {
        return DocumentoHtml.di(sessione.get(percorso).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    /** Il pannello del menu dell'account: deve essercene uno solo. */
    static Element pannello(DocumentoHtml pagina) {
        List<Element> pannelli = pagina.tutti("div").stream()
            .filter(d -> "menu-account".equals(d.getAttributeValue("id")))
            .toList();
        if (pannelli.size() != 1) {
            throw new AssertionError("Attesi un solo pannello del menu dell'account, trovati " + pannelli.size());
        }
        return pannelli.getFirst();
    }

    /** Tutti gli elementi contenuti nella radice, in ordine di documento, radice esclusa. */
    static List<Element> interni(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Element elemento) {
                trovati.add(elemento);
            }
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(interni(annidato));
            }
        }
        return trovati;
    }

    /** Voce personale, legende di Tema e Aspetto, Aiuto ed Esci, nell'ordine in cui compaiono nel menu. */
    static List<String> vociDelMenu(DocumentoHtml pagina) {
        return interni(pannello(pagina)).stream()
            .filter(e -> e.hasAttribute("data-sezione") || "legend".equals(e.getElementName())
                || "summary".equals(e.getElementName()) || e.hasAttribute("data-esci"))
            .map(DocumentoHtml::testo)
            .toList();
    }

    /** Indirizzo della voce personale del menu. */
    static String hrefVocePersonale(DocumentoHtml pagina) {
        return interni(pannello(pagina)).stream()
            .filter(e -> e.hasAttribute("data-sezione"))
            .findFirst()
            .orElseThrow()
            .getAttributeValue("href");
    }

    /** Tema e aspetto salvati per l'account, letti dal database. */
    static List<String> scelta(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
            (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }
}
