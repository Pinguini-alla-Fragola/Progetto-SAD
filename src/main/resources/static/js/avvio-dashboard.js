import { setupWorkspace } from './workspace.js';
import { renderList } from './list-view.js';
import { caricaRichieste } from './richieste-area.js';
import { seguiCodaBanco } from './coda-banco.js';
import { caricaAvvisi, avviaAggiornamentoDisponibilita } from './avvisi-disponibilita-area.js';
import { caricaAvvisiAnnullamento } from './avvisi-annullamento-area.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { initImpostazioniMonitoraggioBanco } from './impostazioni-monitoraggio.js';
import { initPrivacyBanco } from './impostazioni-privacy.js';
import { collegaSbloccoImpostazioni } from './sblocco-impostazioni.js';
import { initImportazioneOpt } from './importazione-opt.js';
import { initOfferteOpt } from './offerte-opt.js';
import { collegaElencoAccountBanco } from './account-banco.js';
import { collegaModiNuovaOpt, collegaModuloNuovaOpt } from './nuova-opt.js';
import { collegaNavigazioneSezioni } from './navigazione.js';
import { collegaProfiloOpt } from './profilo-opt.js';
import { collegaProfiloOperatore } from './profilo-operatore.js';
import { avviaSezioni } from './pagina.js';
import { avviaOperatori } from './operatori.js';
import { avviaComunicazioni } from './comunicazioni.js';
import { avviaNotificheComunicazioni } from './notifiche-comunicazioni.js';
import { collegaTutteLeScelte } from './scelte.js';
import { collegaCampiComune } from './campo-comune.js';
import { collegaRicercheScelte } from './ricerca-scelte.js';
import { avviaAreaBanco } from './area-banco.js';
import { collegaCampiTesto } from './campi-testo.js';

/** Avvia la dashboard del ruolo indicato da body[data-area]. Importare il modulo non ha effetti. */
export function avviaDashboard() {

    const byId = id => document.getElementById(id);
    const area = document.body.dataset.area;

    collegaNavigazioneSezioni();
    setupWorkspace();

    // Le sezioni future mantengono l'anteprima senza chiamare API non disponibili.
    for (const lista of document.querySelectorAll('.picus-list[data-funzione-inattiva]')) {
        renderList(lista, [], { empty: '' });
        for (const controllo of lista.querySelectorAll('input, select, button')) controllo.disabled = true;
    }

    const utenti = area === 'banco' ? byId('account') : null;
    const aggiornaAccountBanco = utenti
        ? collegaElencoAccountBanco(utenti)
        : async () => {};

    for (const form of document.querySelectorAll('[data-form-anteprima]')) {
        form.addEventListener('submit', event => event.preventDefault());
    }
    segnalaFunzioniInattive();

    const formNuovaOpt = byId('nuova-opt');
    if (formNuovaOpt) collegaModuloNuovaOpt(formNuovaOpt, aggiornaAccountBanco);
    collegaModiNuovaOpt(document.querySelector('select[data-modo-opt]'));

    const lavori = [['avvisi di annullamento', caricaAvvisiAnnullamento]];
    if (area === 'banco') {
        lavori.push(
            ['monitoraggio', () => import('./monitoraggio-banco.js')
                .then(({ initMonitoraggioBanco }) => initMonitoraggioBanco())],
            ['sblocco delle impostazioni', () => collegaSbloccoImpostazioni()],
            ['impostazioni del monitoraggio', initImpostazioniMonitoraggioBanco],
            ['privacy dei dati', initPrivacyBanco],
            ['registro delle operazioni', () => import('./registro-operazioni.js')
                .then(({ initRegistroOperazioni }) => initRegistroOperazioni())],
            ['richieste', () => seguiCodaBanco()],
            ['archivio degli esiti', () => import('./archivio-esiti.js')
                .then(({ initArchivioEsiti }) => initArchivioEsiti())],
            ['catalogo', () => import('./catalogo-banco.js').then(({ initCatalogoBanco }) => initCatalogoBanco())],
            ['importazione', () => initImportazioneOpt({ onMutazioneConfermata: () => aggiornaAccountBanco() })],
            ['offerte', () => initOfferteOpt('banco')],
            ['nuovo operatore', avviaOperatori]
        );
    }
    else {
        lavori.push(['avvisi', caricaAvvisi], ['notifiche delle comunicazioni', avviaNotificheComunicazioni]);
        if (area === 'opt') {
            lavori.push(['richieste', () => caricaRichieste(area)],
                ['offerte', () => initOfferteOpt('opt')], ['profilo', collegaProfiloOpt]);
            avviaAggiornamentoDisponibilita();
        }
        lavori.push(['scheda trimestrale', () => import('./scheda-trimestrale.js')
            .then(({ initSchedaTrimestrale }) => initSchedaTrimestrale())]);
        if (area === 'operatore') lavori.push(['profilo', collegaProfiloOperatore]);
    }
    lavori.push(['comunicazioni', avviaComunicazioni]);
    // Scelte, comuni e campi di testo arricchiscono i controlli che le sezioni hanno appena preparato.
    lavori.push(['scelte', collegaTutteLeScelte]);
    if (area === 'banco') {
        lavori.push(['comuni', collegaCampiComune], ['ricerca nelle scelte', collegaRicercheScelte], ['panoramica', avviaAreaBanco]);
    }
    lavori.push(['campi di testo', collegaCampiTesto]);
    const avvio = avviaSezioni(lavori, byId('area-esito'));
    for (const button of document.querySelectorAll('[data-aggiorna]')) {
        button.addEventListener('click', async () => {
            button.disabled = true;
            try {
                if (button.dataset.aggiorna === 'avvisi') await caricaAvvisi();
                else if (button.dataset.aggiorna === 'annullamenti') await caricaAvvisiAnnullamento();
                else await caricaRichieste(area);
            } finally { button.disabled = false; }
        });
    }
    return avvio;
}
