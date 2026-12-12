package it.unina.picus.rendicontazione.comune;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import tools.jackson.core.JacksonException.Reference;

/**
 * Campo del modulo a cui attribuire un errore di formato, ricavato dal percorso JSON indicato dal parser e dalle
 * annotazioni del record. Il messaggio viene sempre dal record, mai dal parser, che può citare il valore ricevuto.
 *
 * @param chiave campo o percorso da correggere
 * @param messaggio messaggio per l'utente
 */
record CampoJson(String chiave, String messaggio) {

    /**
     * Segue il percorso dal record radice finché corrisponde a componenti dichiarati.
     *
     * @param radice record letto come corpo, annotato con {@link JsonRigoroso}
     * @param percorso proprietà e indici dal corpo al valore non valido; vuoto per un errore sull'intero corpo
     * @return campo e messaggio da restituire al client
     */
    static CampoJson del(Class<?> radice, List<Reference> percorso) {
        JsonRigoroso regole = radice.getAnnotation(JsonRigoroso.class);
        Nodo nodo = new Nodo(regole.campo(), "", regole.messaggio(), radice);
        for (Reference passo : percorso) {
            Optional<Nodo> prossimo = nodo.passo(passo);
            if (prossimo.isEmpty()) {
                // Campo non previsto: l'errore riguarda l'oggetto che lo contiene.
                return nodo.oggetto();
            }
            nodo = prossimo.get();
        }
        return new CampoJson(nodo.chiave(), nodo.messaggio());
    }

    /**
     * Punto raggiunto lungo il percorso.
     *
     * @param chiave campo dell'errore se il percorso finisce qui
     * @param prefisso prefisso dei campi annidati, con il punto finale; vuoto per il corpo
     * @param messaggio messaggio dell'errore se il percorso finisce qui
     * @param tipo tipo dichiarato del valore
     */
    private record Nodo(String chiave, String prefisso, String messaggio, Type tipo) {

        /** Proprietà o indice successivo; vuoto se la proprietà non è un componente del record. */
        Optional<Nodo> passo(Reference passo) {
            return passo.getPropertyName() == null
                    ? Optional.of(elemento(passo.getIndex()))
                    : componente(passo.getPropertyName());
        }

        private Optional<Nodo> componente(String nome) {
            if (!(tipo instanceof Class<?> classe) || !classe.isRecord()) {
                return Optional.of(this);
            }
            return Arrays.stream(classe.getRecordComponents())
                    .filter(componente -> componente.getName().equals(nome))
                    .findFirst()
                    .map(componente -> figlio(componente, messaggioDi(classe)));
        }

        private Nodo figlio(RecordComponent componente, String messaggioOggetto) {
            FormatoJson formato = componente.getAnnotation(FormatoJson.class);
            String nome = formato == null || formato.campo().isEmpty() ? componente.getName() : formato.campo();
            String percorso = prefisso + nome;
            String messaggioCampo = formato == null ? messaggioOggetto : formato.value();
            return new Nodo(percorso, percorso + ".", messaggioCampo, componente.getGenericType());
        }

        /**
         * Un elemento di una lista di record ha un percorso proprio; un valore semplice resta sulla lista. Il parser
         * indica un indice solo dentro un elenco, che nei record letti è sempre una {@code List}.
         */
        private Nodo elemento(int indice) {
            if (!(tipo instanceof ParameterizedType lista)) {
                return this;
            }
            Type elemento = lista.getActualTypeArguments()[0];
            if (elemento instanceof Class<?> classe && classe.isAnnotationPresent(JsonRigoroso.class)) {
                String percorso = chiave + "[" + indice + "]";
                return new Nodo(percorso, percorso + ".", messaggioDi(classe), classe);
            }
            return new Nodo(chiave, prefisso, messaggio, elemento);
        }

        CampoJson oggetto() {
            String messaggioOggetto = tipo instanceof Class<?> classe ? messaggioDi(classe) : messaggio;
            return new CampoJson(chiave, messaggioOggetto);
        }

        private String messaggioDi(Class<?> classe) {
            JsonRigoroso regole = classe.getAnnotation(JsonRigoroso.class);
            return regole == null ? messaggio : regole.messaggio();
        }
    }
}
