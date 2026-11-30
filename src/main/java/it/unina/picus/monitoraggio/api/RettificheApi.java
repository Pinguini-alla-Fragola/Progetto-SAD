package it.unina.picus.monitoraggio.api;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import java.time.Instant;
import java.util.List;

/** Permette al Banco di configurare la rettifica dei due tipi di rendicontazione. */
public interface RettificheApi {
    List<FinestraRettifica> elenco(IdentitaAutenticata attore);
    FinestraRettifica aggiorna(IdentitaAutenticata attore, TipoInvio tipo, Boolean abilitate, Instant scadenza);
    StatoRettifica stato(IdentitaAutenticata attore, TipoInvio tipo);

    enum TipoInvio {
        SCHEDE((short) 2, RuoloUtente.OPERATORE),
        CONTEGGI((short) 1, RuoloUtente.OPT);

        private final short id;
        private final RuoloUtente ruolo;
        TipoInvio(short id, RuoloUtente ruolo) {
            this.id = id;
            this.ruolo = ruolo;
        }
        public short id() { return id; }
        public RuoloUtente ruolo() { return ruolo; }
    }

    record FinestraRettifica(TipoInvio tipoInvio, boolean abilitate, Instant scadenza) {
        public boolean consente(Instant adesso) {
            return abilitate && (scadenza == null || !adesso.isAfter(scadenza));
        }
    }

    record StatoRettifica(boolean consentite, Instant scadenza) {}
}
