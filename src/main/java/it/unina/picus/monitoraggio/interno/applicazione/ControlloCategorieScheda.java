package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;

/**
 * Controllo dei conteggi di una scheda contro la configurazione del suo trimestre, lo stesso per il primo invio e per
 * le rettifiche: una rettifica non può dichiarare categorie che il primo invio avrebbe rifiutato.
 */
final class ControlloCategorieScheda {

    static final String CONFIGURAZIONE_NON_PUBBLICATA =
            "Configurazione delle categorie non ancora pubblicata dal Banco per il trimestre selezionato";

    private ControlloCategorieScheda() {}

    /**
     * Blocca in lettura la configurazione del trimestre fino al commit, così una pubblicazione concorrente attende, e
     * verifica che i conteggi usino solo le categorie pubblicate.
     *
     * @param categorie configurazioni per trimestre di TM-OP-01
     * @param trimestre periodo della scheda
     * @param dati dati dichiarati
     * @return configurazione di categorie da associare alla scheda; {@code null} nel regime transitorio {@code v0.1}
     * @throws it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException se il trimestre non
     *         accetta invii
     * @throws DatiSchedaNonValidiException se un conteggio usa una categoria non pubblicata per il trimestre
     */
    static UUID verifica(CategorieSchedeRendicontabili categorie, Trimestre trimestre, DatiSchedaOperatore dati) {
        ConfigurazioneTrimestre conf = categorie.configurazionePerInvio(trimestre);
        conf.richiediInvii(CONFIGURAZIONE_NON_PUBBLICATA);
        conf.versionePubblicata().ifPresent(pubblicata -> {
            Set<String> ammesse = pubblicata.codiciAmmessi();
            if (!ammesse.containsAll(dati.conteggi().keySet())) {
                throw new DatiSchedaNonValidiException(Map.of("conteggi",
                        "Contiene categorie non previste dalla configurazione pubblicata per il trimestre"));
            }
        });
        return conf.versioneAssegnata().map(VersioneCategorie::id).orElse(null);
    }
}
