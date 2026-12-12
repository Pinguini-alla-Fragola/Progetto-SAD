package it.unina.picus.utenze.web;

import java.util.ArrayList;
import java.util.List;

import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Document;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;

/** Lettura delle pagine di accesso e di stato con il parser dei template Thymeleaf. */
final class PaginaHtml {
    private final List<Element> elementi;

    private PaginaHtml(Document documento) {
        this.elementi = elementi(documento);
    }

    static PaginaHtml di(String html) {
        try {
            return new PaginaHtml(new DOMMarkupParser(ParseConfiguration.htmlConfiguration()).parse("pagina", html));
        } catch (ParseException e) {
            throw new IllegalArgumentException("HTML non leggibile", e);
        }
    }

    /**
     * {@code href} dei collegamenti «Stato dei servizi» ({@code data-stato-servizi}): il testo cambia con lo stato
     * letto dallo script.
     */
    List<String> linkStatoServizi() {
        return elementi.stream()
            .filter(e -> e.elementNameMatches("a") && e.hasAttribute("data-stato-servizi"))
            .map(e -> e.getAttributeValue("href"))
            .toList();
    }

    /** Fogli di stile, script e file dei dati ({@code data-sorgente}) indicati dalla pagina di stato. */
    List<String> risorse() {
        List<String> risorse = new ArrayList<>();
        for (Element elemento : elementi) {
            if (elemento.elementNameMatches("link") && "stylesheet".equals(elemento.getAttributeValue("rel"))) {
                risorse.add(elemento.getAttributeValue("href"));
            } else if (elemento.elementNameMatches("script") && elemento.hasAttribute("src")) {
                risorse.add(elemento.getAttributeValue("src"));
            } else if (elemento.elementNameMatches("body") && elemento.hasAttribute("data-sorgente")) {
                risorse.add(elemento.getAttributeValue("data-sorgente"));
            }
        }
        return risorse;
    }

    /**
     * Destinazioni del link «Accedi a PICUS» della pagina di stato: l'{@code href} valido senza JavaScript e
     * {@code data-accesso} letto dallo script.
     */
    List<String> linkDiAccesso() {
        List<String> accessi = new ArrayList<>();
        for (Element elemento : elementi) {
            if (elemento.elementNameMatches("a") && elemento.hasAttribute("data-link-accesso")) {
                accessi.add(elemento.getAttributeValue("href"));
            } else if (elemento.elementNameMatches("body") && elemento.hasAttribute("data-accesso")) {
                accessi.add(elemento.getAttributeValue("data-accesso"));
            }
        }
        return accessi;
    }

    boolean haUnModulo() {
        return elementi.stream().anyMatch(e -> e.elementNameMatches("form"));
    }

    String testo() {
        StringBuilder testo = new StringBuilder();
        for (Element elemento : elementi) {
            if (elemento.elementNameMatches("body")) {
                testo.append(testo(elemento));
            }
        }
        return testo.toString();
    }

    /** Il nodo, se è un elemento, e tutti gli elementi che contiene, in ordine. */
    private static List<Element> elementi(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        if (radice instanceof Element elemento) {
            trovati.add(elemento);
        }
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(elementi(annidato));
            }
        }
        return trovati;
    }

    /** Testo visibile del nodo: i commenti non contano. */
    private static String testo(INestableNode radice) {
        StringBuilder testo = new StringBuilder();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Text parte) {
                testo.append(parte.getContent()).append(' ');
            } else if (figlio instanceof INestableNode annidato) {
                testo.append(testo(annidato)).append(' ');
            }
        }
        return testo.toString().replaceAll("\\s+", " ");
    }
}
