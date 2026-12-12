package it.unina.picus.comunicazioni.api;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/** Porta di scrittura delle notifiche della rendicontazione, chiamata dal modulo Monitoraggio (#383). */
public interface NotificheMonitoraggioApi {

    /**
     * Notifica a ogni account attivo del Banco che le schede del trimestre sono complete. Va chiamato nella
     * transazione che registra l'ultima scheda attesa; più chiamate per lo stesso trimestre producono una sola
     * notifica per account.
     *
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @throws IllegalArgumentException se il trimestre non è tra 1 e 4
     */
    void notificaSchedeComplete(int anno, int trimestre);

    /**
     * Notifica a ogni account attivo del Banco un passaggio del trimestre tra completo e incompleto, contato dal
     * servizio della rendicontazione. Il passaggio si registra solo se il suo progressivo supera l'ultimo già
     * registrato per quel trimestre: un evento consegnato di nuovo, o dopo uno più recente, non crea notifiche. Va
     * chiamato in una transazione; la notifica parte al commit.
     *
     * @param passaggio trimestre completato o riaperto
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @param progressivo numero del passaggio per quel trimestre, da 1
     * @return {@code true} se il passaggio è nuovo e registrato, {@code false} se superato o già registrato
     * @throws IllegalArgumentException se il trimestre non è tra 1 e 4 o il progressivo non è positivo
     */
    boolean notificaPassaggioTrimestre(PassaggioTrimestre passaggio, int anno, int trimestre, int progressivo);

    /** Passaggi del trimestre che il Banco riceve come notifica. */
    enum PassaggioTrimestre {
        /** Ogni scheda attesa è arrivata. */
        COMPLETATO(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE),
        /** Il trimestre era completo e ora attende altre schede. */
        RIAPERTO(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO);

        private final TipoAvviso tipo;

        PassaggioTrimestre(TipoAvviso tipo) {
            this.tipo = tipo;
        }

        /** {@return tipo della notifica registrata} */
        public TipoAvviso tipo() {
            return tipo;
        }
    }
}
