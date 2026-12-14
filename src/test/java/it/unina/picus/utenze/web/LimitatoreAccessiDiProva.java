package it.unina.picus.utenze.web;

import org.springframework.context.ApplicationContext;

/**
 * Supporto dei test della #376: azzera il limitatore degli accessi falliti dai test di altri pacchetti.
 *
 * LimitatoreAccessi è visibile solo nel pacchetto utenze.web e conta i fallimenti per email digitata in memoria, per
 * tutta la vita del contesto Spring. Nel contesto condiviso da @IntegrazionePostgresql i login falliti di classi
 * diverse si sommano, quindi i test che li provocano lo azzerano prima di ogni caso, come fanno già i test di Utenze.
 */
public final class LimitatoreAccessiDiProva {

    private LimitatoreAccessiDiProva() {
    }

    /**
     * Dimentica tutti i tentativi falliti registrati dal limitatore del contesto.
     *
     * @param contesto contesto Spring del test
     */
    public static void azzera(ApplicationContext contesto) {
        contesto.getBean(LimitatoreAccessi.class).azzeraTutto();
    }
}
