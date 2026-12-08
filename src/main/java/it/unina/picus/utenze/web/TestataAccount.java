package it.unina.picus.utenze.web;

import java.util.List;
import java.util.Locale;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;
import it.unina.picus.utenze.web.OpzioniInterfaccia.Opzione;

/**
 * Dati del menu dell'account nella testata di ogni pagina dell'area riservata, e tema e aspetto da applicare già
 * nell'HTML.
 *
 * @param nome nome visualizzato dell'account
 * @param iniziali iniziali del nome, per il cerchio
 * @param urlFoto indirizzo della foto con la sua versione, oppure {@code null} per mostrare le iniziali
 * @param ruolo nome del ruolo mostrato sotto il nome
 * @param area area di lavoro del ruolo ({@code banco}, {@code opt} o {@code operatore}): indirizzo della dashboard e
 *        categorie del centro notifiche
 * @param sezione voce del menu verso le impostazioni del Banco o il profilo
 * @param tema codice del tema scelto, valore di {@code data-tema}
 * @param aspetto codice dell'aspetto scelto, valore di {@code data-aspetto}
 * @param temi temi fra cui scegliere
 * @param aspetti aspetti fra cui scegliere
 * @param aiuto voci del menu Aiuto
 */
record TestataAccount(String nome, String iniziali, String urlFoto, String ruolo, String area, SezioneAccount sezione,
        String tema, String aspetto, List<Opzione> temi, List<Opzione> aspetti, List<VoceAiuto> aiuto) {

    static TestataAccount di(Intestazione intestazione) {
        RuoloUtente ruolo = intestazione.ruolo();
        String urlFoto = intestazione.fotoVersione() == null ? null
                : "/api/erogatori/opt/" + intestazione.accountId() + "/foto?v=" + intestazione.fotoVersione();
        return new TestataAccount(intestazione.nome(), intestazione.iniziali(), urlFoto, nomeRuolo(ruolo),
                ruolo.name().toLowerCase(Locale.ROOT), SezioneAccount.di(ruolo), intestazione.tema().name(),
                intestazione.aspetto().name(), OpzioniInterfaccia.TEMI, OpzioniInterfaccia.ASPETTI,
                ContenutoAiuto.VOCI);
    }

    private static String nomeRuolo(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco";
            case OPT -> "Organizzazione partner";
            case OPERATORE -> "Operatore del Banco";
        };
    }

    /**
     * Sezione personale della dashboard del ruolo, raggiunta dal menu dell'account.
     *
     * @param etichetta nome della voce
     * @param indirizzo pagina e sezione della dashboard
     * @param icona simbolo di {@code icons.svg}
     */
    record SezioneAccount(String etichetta, String indirizzo, String icona) {

        static SezioneAccount di(RuoloUtente ruolo) {
            return switch (ruolo) {
                case BANCO -> new SezioneAccount("Impostazioni", "/banco/dashboard#impostazioni", "settings");
                case OPT -> new SezioneAccount("Profilo", "/opt/dashboard#profilo", "profile");
                case OPERATORE -> new SezioneAccount("Profilo", "/operatore/dashboard#sicurezza", "profile");
            };
        }
    }
}
