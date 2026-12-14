package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Etichette delle misure mostrate nelle notifiche sul telefono. Sono fisse nel codice: le misure del progetto
 * (catalogo iniziale, V2), senza «Altro». Il nome registrato sull'avviso serve solo a scegliere l'etichetta: un nome
 * cambiato dal Banco o una misura nuova non ne hanno una, così nessun testo scritto a mano arriva a Firebase.
 */
final class EtichetteMisure {

    private static final Map<String, String> PER_NOME = Stream.of(
                    "Accoglienza e ascolto",
                    "Informazione consulenza e orientamento",
                    "Accompagnamento ai servizi",
                    "Sostegno psicologico",
                    "Educativa alimentare",
                    "Gestione del bilancio familiare",
                    "Sostegno scolastico",
                    "Sostegno educativo agli adulti",
                    "Orientamento alla ricerca di lavoro",
                    "Prima assistenza medica",
                    "Tutela legale")
            .collect(Collectors.toUnmodifiableMap(EtichetteMisure::chiave, Function.identity()));

    private EtichetteMisure() {
    }

    /**
     * Etichetta della misura per l'anteprima della notifica.
     *
     * @param nomeMisura nome della misura registrato sull'avviso, o {@code null}
     * @return l'etichetta fissa della misura, o {@code null} se il nome non è una delle misure del progetto
     */
    static String di(String nomeMisura) {
        return nomeMisura == null ? null : PER_NOME.get(chiave(nomeMisura));
    }

    /** Il nome senza differenze di maiuscole e di spazi. */
    private static String chiave(String nome) {
        return nome.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ITALIAN);
    }
}
