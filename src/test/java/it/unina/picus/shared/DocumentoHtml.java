package it.unina.picus.shared;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;

/** Lettura di una pagina resa, con il parser dei template Thymeleaf: elementi, classi, id e testo visibile. */
public final class DocumentoHtml {
    private final List<Element> elementi;

    private DocumentoHtml(List<Element> elementi) {
        this.elementi = elementi;
    }

    public static DocumentoHtml di(String html) {
        try {
            return new DocumentoHtml(discendenti(new DOMMarkupParser(ParseConfiguration.htmlConfiguration())
                .parse("pagina", html)));
        } catch (ParseException e) {
            throw new IllegalArgumentException("HTML non leggibile", e);
        }
    }

    /** Elementi con questo nome, in ordine di documento. */
    public List<Element> tutti(String nome) {
        return elementi.stream().filter(e -> e.elementNameMatches(nome)).toList();
    }

    /** Elementi che hanno la classe, in ordine di documento. */
    public List<Element> conClasse(String classe) {
        return elementi.stream().filter(e -> haClasse(e, classe)).toList();
    }

    /** Valori degli attributi {@code id}, in ordine di documento, ripetizioni comprese. */
    public List<String> id() {
        return elementi.stream().filter(e -> e.hasAttribute("id")).map(e -> e.getAttributeValue("id")).toList();
    }

    public static boolean haClasse(Element elemento, String classe) {
        String classi = elemento.getAttributeValue("class");
        return classi != null && Arrays.asList(classi.strip().split("\\s+")).contains(classe);
    }

    /** Elementi con questo nome contenuti nella radice, radice esclusa. */
    public static List<Element> dentro(Element radice, String nome) {
        return interni(radice).stream().filter(e -> e.elementNameMatches(nome)).toList();
    }

    /** Tutti gli elementi contenuti nella radice, in ordine di documento, radice esclusa. */
    public static List<Element> interni(INestableNode radice) {
        return discendenti(radice).stream().filter(e -> e != radice).toList();
    }

    /** Testo visibile dell'elemento come lo legge il browser, con gli spazi ridotti a uno: i commenti non contano. */
    public static String testo(INestableNode radice) {
        return testoGrezzo(radice).replaceAll("\\s+", " ").strip();
    }

    private static String testoGrezzo(INestableNode radice) {
        StringBuilder testo = new StringBuilder();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Text parte) {
                testo.append(parte.getContent());
            } else if (figlio instanceof INestableNode annidato) {
                testo.append(testoGrezzo(annidato));
            }
        }
        return testo.toString();
    }

    /** Il nodo, se è un elemento, e tutti gli elementi che contiene, in ordine. */
    private static List<Element> discendenti(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        if (radice instanceof Element elemento) {
            trovati.add(elemento);
        }
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(discendenti(annidato));
            }
        }
        return trovati;
    }
}
