import { esci } from './area-client.js';
import { setupWorkspace } from './workspace.js';
import { renderList } from './list-view.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';
import { caricaRichieste } from './richieste-area.js';
import { caricaAvvisi, avviaAggiornamentoDisponibilita } from './avvisi-disponibilita-area.js';
import { caricaAvvisiAnnullamento } from './avvisi-annullamento-area.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { initConteggiOpt } from './conteggi-opt.js';
import { initImpostazioniMonitoraggioBanco } from './impostazioni-monitoraggio.js';
import { initImportazioneOpt } from './importazione-opt.js';
import { initOfferteOpt } from './offerte-opt.js';
import { initSchedeOperatore } from './schede-operatore.js';
import { collegaElencoAccountBanco } from './account-banco.js';
import { collegaModuloNuovaOpt } from './nuova-opt.js';
import { collegaNavigazioneSezioni } from './navigazione.js';
import { collegaProfiloOpt } from './profilo-opt.js';

/** Avvia la dashboard del ruolo indicato da body[data-area]. Importare il modulo non ha effetti. */
export function avviaDashboard() {

    const byId = id => document.getElementById(id);
    const area = document.body.dataset.area;

    byId('logout').addEventListener('click', async () => {
        try { await esci(); }
        catch (causa) { byId('area-esito').textContent = causa.message; }
    });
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
        ? collegaElencoAccountBanco(utenti, { esitoEl: byId('area-esito') })
        : async () => {};

    for (const form of document.querySelectorAll('[data-form-anteprima]')) {
        form.addEventListener('submit', event => event.preventDefault());
    }
    segnalaFunzioniInattive();

    const formNuovaOpt = byId('nuova-opt');
    if (formNuovaOpt) collegaModuloNuovaOpt(formNuovaOpt, aggiornaAccountBanco);

    const lavori = [['avvisi di annullamento', caricaAvvisiAnnullamento]];
    if (area === 'banco') {
        lavori.push(
            ['conteggi', () => initConteggiOpt(area)],
            ['impostazioni del monitoraggio', initImpostazioniMonitoraggioBanco],
            ['richieste', () => caricaRichieste(area)],
            ['catalogo', () => import('./catalogo-banco.js').then(({ initCatalogoBanco }) => initCatalogoBanco())],
            ['importazione', () => initImportazioneOpt({ onMutazioneConfermata: () => aggiornaAccountBanco() })],
            ['offerte', () => initOfferteOpt('banco')]
        );
    }
    else {
        lavori.push(['avvisi', caricaAvvisi]);
        if (area === 'opt') {
            lavori.push(['conteggi', () => initConteggiOpt(area)], ['richieste', () => caricaRichieste(area)],
                ['offerte', () => initOfferteOpt('opt')], ['profilo', collegaProfiloOpt]);
            avviaAggiornamentoDisponibilita();
        }
        if (area === 'operatore') lavori.push(['schede', initSchedeOperatore]);
    }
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

/**
 * Avvia le sezioni insieme: una che non parte, anche per un errore immediato, non ferma le altre. Il guasto resta
 * nella console con il nome della sezione e la pagina chiede di ricaricare.
 *
 * @param {Array<[string, () => *]>} lavori nome della sezione e funzione che la avvia
 * @returns {Promise<string[]>} i nomi delle sezioni che non sono partite
 */
export async function avviaSezioni(lavori, esito) {
    const esiti = await Promise.allSettled(lavori.map(([, avvia]) => new Promise(resolve => resolve(avvia()))));
    const falliti = [];
    esiti.forEach(({ status, reason }, i) => {
        if (status !== 'rejected') return;
        falliti.push(lavori[i][0]);
        console.error('Avvio non riuscito: ' + lavori[i][0], reason);
    });
    if (falliti.length && esito) esito.textContent = 'Una sezione della pagina non si è caricata. Ricarica la pagina.';
    return falliti;
}
