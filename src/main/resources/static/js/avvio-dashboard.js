import { setupWorkspace } from './workspace.js';
import { renderList } from './list-view.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';
import { caricaRichieste } from './richieste-area.js';
import { caricaAvvisi, avviaAggiornamentoDisponibilita } from './avvisi-disponibilita-area.js';
import { caricaAvvisiAnnullamento } from './avvisi-annullamento-area.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { initConteggiOpt } from './conteggi-opt.js';
import { initImpostazioniMonitoraggioBanco } from './impostazioni-monitoraggio.js';
import { initPrivacyBanco } from './impostazioni-privacy.js';
import { collegaSbloccoImpostazioni } from './sblocco-impostazioni.js';
import { initImportazioneOpt } from './importazione-opt.js';
import { initOfferteOpt } from './offerte-opt.js';
import { initSchedeOperatore } from './schede-operatore.js';
import { collegaElencoAccountBanco } from './account-banco.js';
import { collegaModiNuovaOpt, collegaModuloNuovaOpt } from './nuova-opt.js';
import { collegaNavigazioneSezioni } from './navigazione.js';
import { collegaProfiloOpt } from './profilo-opt.js';
import { collegaReferenteOpt } from './referente-opt.js';
import { avviaSezioni } from './pagina.js';
import { initSchedeBanco } from './schede-banco.js';
import { avviaOperatori } from './operatori.js';
import { avviaComunicazioni } from './comunicazioni.js';
import { avviaNotificheComunicazioni } from './notifiche-comunicazioni.js';
import { collegaTutteLeScelte } from './scelte.js';
import { collegaCampiComune } from './campo-comune.js';
import { collegaRicercheScelte } from './ricerca-scelte.js';
import { avviaAreaBanco, collegaRendicontazioneBanco } from './area-banco.js';
import { collegaCampiTesto } from './campi-testo.js';

/** Avvia la dashboard del ruolo indicato da body[data-area]. Importare il modulo non ha effetti. */
export function avviaDashboard() {

    const byId = id => document.getElementById(id);
    const area = document.body.dataset.area;

    const periodo = ultimoTrimestreConcluso();
    for (const input of document.querySelectorAll('[data-anno]')) {
        input.value = periodo.anno;
        const trimestre = input.form?.elements.namedItem('trimestre');
        if (trimestre) trimestre.value = String(periodo.trimestre);
    }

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
    // Avvio delle due sezioni che la Rendicontazione consulta da sola, per id del loro modulo di consultazione.
    const rendicontazione = new Map();
    const perRendicontazione = (idModulo, avvia) => () => {
        const avvio = new Promise(resolve => resolve(avvia()));
        rendicontazione.set(idModulo, avvio);
        return avvio;
    };
    if (area === 'banco') {
        lavori.push(
            ['conteggi', perRendicontazione('riepilogo-opt', () => initConteggiOpt(area))],
            ['sblocco delle impostazioni', () => collegaSbloccoImpostazioni()],
            ['impostazioni del monitoraggio', initImpostazioniMonitoraggioBanco],
            ['privacy dei dati', initPrivacyBanco],
            ['registro delle operazioni', () => import('./registro-operazioni.js')
                .then(({ initRegistroOperazioni }) => initRegistroOperazioni())],
            ['richieste', () => caricaRichieste(area)],
            ['archivio degli esiti', () => import('./archivio-esiti.js')
                .then(({ initArchivioEsiti }) => initArchivioEsiti())],
            ['catalogo', () => import('./catalogo-banco.js').then(({ initCatalogoBanco }) => initCatalogoBanco())],
            ['importazione', () => initImportazioneOpt({ onMutazioneConfermata: () => aggiornaAccountBanco() })],
            ['offerte', () => initOfferteOpt('banco')],
            ['schede ricevute', perRendicontazione('riepilogo-schede', initSchedeBanco)],
            ['nuovo operatore', avviaOperatori]
        );
    }
    else {
        lavori.push(['avvisi', caricaAvvisi], ['notifiche delle comunicazioni', avviaNotificheComunicazioni]);
        if (area === 'opt') {
            lavori.push(['conteggi', () => initConteggiOpt(area)], ['richieste', () => caricaRichieste(area)],
                ['offerte', () => initOfferteOpt('opt')], ['profilo', collegaProfiloOpt],
                ['referente', collegaReferenteOpt]);
            avviaAggiornamentoDisponibilita();
        }
        if (area === 'operatore') lavori.push(['schede', initSchedeOperatore]);
    }
    lavori.push(['comunicazioni', avviaComunicazioni]);
    // Scelte, comuni e campi di testo arricchiscono i controlli che le sezioni hanno appena preparato.
    lavori.push(['scelte', collegaTutteLeScelte]);
    if (area === 'banco') {
        lavori.push(['comuni', collegaCampiComune], ['ricerca nelle scelte', collegaRicercheScelte], ['panoramica', avviaAreaBanco]);
    }
    lavori.push(['campi di testo', collegaCampiTesto]);
    // avviaSezioni chiama subito ogni avvio, quindi al ritorno la mappa della Rendicontazione è completa.
    const avvio = avviaSezioni(lavori, byId('area-esito'));
    if (area === 'banco') collegaRendicontazioneBanco(rendicontazione);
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
