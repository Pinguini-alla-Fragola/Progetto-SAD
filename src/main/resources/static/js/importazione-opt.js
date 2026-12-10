import { api, ErroreHttp } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { el } from './dom.js';
import { mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { LetturaRecente } from './lettura-recente.js';
import { registraErrore, ripiega } from './registro-errori.js';

const DIMENSIONE_MASSIMA_CSV = 1024 * 1024;
const ACCOUNT_NON_AGGIORNATI = 'Elenco Account non aggiornato dopo l’importazione';

const ETICHETTE_ESITO = {
    CREATA: 'Creata',
    AGGIORNATA: 'Aggiornata',
    INVARIATA: 'Invariata',
    SCARTATA: 'Scartata'
};

/** Etichette del controllo prima dell'importazione: dicono che cosa succederà a ogni riga. */
const ETICHETTE_PREVISTE = {
    CREATA: 'Nuova',
    AGGIORNATA: 'Da aggiornare',
    INVARIATA: 'Invariata',
    SCARTATA: 'Con errori'
};
const TESTO_PASSO_CONTROLLO = 'Prima dell’importazione vedi quante righe sono valide e quali hanno errori.';

const CLASSI_ESITO = {
    CREATA: 'badge-confermata',
    AGGIORNATA: 'badge-presa_in_carico',
    INVARIATA: 'badge-annullata',
    SCARTATA: 'badge-rifiutata'
};

function impostaErroreCampo(input, messaggio) {
    const contenitore = input?.closest?.('label') ?? input?.parentElement;
    if (!input || !contenitore) return;
    input.setAttribute('aria-invalid', 'true');
    const err = el('span', messaggio, 'picus-errore');
    err.setAttribute('role', 'alert');
    contenitore.append(err);
    input.focus?.();
}

function renderReport(rapportoEl, righe, etichette = ETICHETTE_ESITO) {
    if (!rapportoEl) return;
    const rows = (Array.isArray(righe) ? righe : []).map(voce => {
        const riga = el('article', null, 'account-row');
        const numero = voce?.numeroRiga ?? '—';
        const esitoCode = String(voce?.esito || 'SCARTATA');
        const motivi = Array.isArray(voce?.motivi) && voce.motivi.length > 0
            ? voce.motivi.join(' · ')
            : 'Nessuna segnalazione';

        const cellaRiga = el('div', null, 'account-cell');
        cellaRiga.append(el('span', 'Riga', 'cell-label'), el('strong', `Riga ${numero}`));

        const cellaEsito = el('div', null, 'account-cell');
        cellaEsito.append(
            el('span', 'Esito', 'cell-label'),
            el('span', etichette[esitoCode] || esitoCode, 'badge-stato ' + (CLASSI_ESITO[esitoCode] || ''))
        );

        const cellaMotivi = el('div', null, 'account-cell');
        cellaMotivi.append(el('span', 'Motivi e segnalazioni', 'cell-label'), el('span', motivi));

        riga.append(cellaRiga, cellaEsito, cellaMotivi);
        return listRow(riga, {
            text: `Riga ${numero} ${etichette[esitoCode] || esitoCode} ${motivi}`,
            filters: { esito: esitoCode },
            data: voce
        });
    });

    rapportoEl.hidden = false;
    renderList(rapportoEl, rows, {
        searchLabel: 'Cerca nel report CSV',
        placeholder: 'Numero riga, esito o motivo',
        filters: [{ key: 'esito', label: 'Esito', labels: etichette }],
        columns: ['Riga', 'Esito', 'Motivi e segnalazioni'],
        empty: 'Il file CSV non contiene righe dati da importare.'
    });
}

function contaEsiti(righe) {
    const totali = { CREATA: 0, AGGIORNATA: 0, INVARIATA: 0, SCARTATA: 0 };
    for (const voce of righe) {
        const chiave = String(voce?.esito || '');
        if (Object.hasOwn(totali, chiave)) totali[chiave]++;
    }
    return totali;
}

/**
 * Riepilogo del controllo: quante righe l'importazione creerebbe, aggiornerebbe, lascerebbe com'erano o scarterebbe.
 *
 * @param {Array<{ esito?: string }>} righe esiti previsti
 * @returns {{ testo: string, daImportare: number }}
 */
export function riepilogoVerifica(righe) {
    if (!Array.isArray(righe) || righe.length === 0) {
        return { testo: 'Il file non contiene righe da importare.', daImportare: 0 };
    }
    const totali = contaEsiti(righe);
    const daImportare = totali.CREATA + totali.AGGIORNATA;
    const testo = `Su ${righe.length} ${righe.length === 1 ? 'riga' : 'righe'}: ${totali.CREATA} nuove, `
        + `${totali.AGGIORNATA} da aggiornare, ${totali.INVARIATA} invariate, ${totali.SCARTATA} con errori.`
        + (daImportare ? '' : ' Non c’è niente da importare: correggi il file e caricalo di nuovo.');
    return { testo, daImportare };
}

function riepilogoConteggi(righe) {
    if (!Array.isArray(righe) || righe.length === 0) {
        return 'File elaborato: nessuna riga dati presente.';
    }
    const totali = contaEsiti(righe);
    return `Importazione completata su ${righe.length} ${righe.length === 1 ? 'riga' : 'righe'}: `
        + `${totali.CREATA} create, ${totali.AGGIORNATA} aggiornate, `
        + `${totali.INVARIATA} invariate, ${totali.SCARTATA} scartate.`;
}

/** Collega il modulo Banco di importazione CSV delle organizzazioni partner (#200). */
export function initImportazioneOpt({ onMutazioneConfermata } = {}) {
    const form = document.getElementById('csv');
    const rapportoEl = document.getElementById('rapporto-csv');
    if (!form || !rapportoEl) return;
    if (form.dataset?.importazioneAttiva === 'true') return;
    if (form.dataset) form.dataset.importazioneAttiva = 'true';

    const fieldset = form.querySelector('fieldset.campi-form');
    const fileInput = form.querySelector('input[type="file"][name="file"]') || form.querySelector('input[type="file"]');
    const submitBtn = form.querySelector('button[type="submit"]');
    const esitoEl = form.querySelector('.picus-esito');
    const prontoEl = form.querySelector('#csv-file-pronto');
    const nomeFileEl = form.querySelector('[data-nome-file]');

    if (fieldset) fieldset.disabled = false;

    let invioInCorso = false;
    /** File controllato con righe da importare: solo questo si può importare. */
    let fileVerificato = null;
    /** Controlli del file: uno nuovo annulla il precedente, la cui risposta arriverebbe tardi. */
    const controlli = new LetturaRecente();

    const aggiornaStatoFile = () => {
        const file = fileInput?.files?.[0];
        if (submitBtn) submitBtn.disabled = invioInCorso || !file || file !== fileVerificato;
    };
    /** Il campo file è invisibile sopra la zona: il nome del file scelto si legge qui. */
    const mostraNomeFile = file => {
        if (!nomeFileEl) return;
        nomeFileEl.textContent = file?.name ?? '';
        nomeFileEl.hidden = !file;
    };
    const scriviPassoControllo = testo => {
        if (prontoEl) prontoEl.textContent = testo;
    };
    const nascondiReport = () => {
        rapportoEl.hidden = true;
        rapportoEl.replaceChildren();
    };

    /** Controlla il file scelto senza registrare nulla e mostra che cosa succederebbe a ogni riga. */
    const verificaFile = async () => {
        const controllo = controlli.avvia();
        fileVerificato = null;
        pulisciErroriForm(form);
        mostraEsito(esitoEl, '');
        nascondiReport();
        aggiornaStatoFile();
        const file = fileInput?.files?.[0];
        mostraNomeFile(file);
        if (!file) return scriviPassoControllo(TESTO_PASSO_CONTROLLO);
        if (file.size > DIMENSIONE_MASSIMA_CSV) {
            scriviPassoControllo(TESTO_PASSO_CONTROLLO);
            return impostaErroreCampo(fileInput, 'Il file CSV può pesare al massimo 1 MB.');
        }
        scriviPassoControllo('Controllo del file in corso…');
        const corpo = new FormData();
        corpo.append('file', file, file.name);
        try {
            const risultato = await api('/api/opt/importazioni/verifica',
                { method: 'POST', body: corpo, signal: controllo.signal });
            if (!controllo.attuale()) return;
            const righe = Array.isArray(risultato?.righe) ? risultato.righe : [];
            const { testo, daImportare } = riepilogoVerifica(righe);
            scriviPassoControllo(testo);
            if (righe.length) renderReport(rapportoEl, righe, ETICHETTE_PREVISTE);
            fileVerificato = daImportare ? file : null;
        } catch (causa) {
            if (!controllo.attuale()) return;
            scriviPassoControllo(TESTO_PASSO_CONTROLLO);
            if (causa instanceof ErroreHttp && (causa.stato === 400 || causa.stato === 413)) {
                impostaErroreCampo(fileInput, causa.messaggioServer || causa.message);
            } else {
                mostraEsito(esitoEl, causa instanceof ErroreHttp ? causa.message
                    : 'Connessione non disponibile: il file non è stato controllato. Riprova.', { errore: true });
            }
        } finally {
            if (controllo.attuale()) aggiornaStatoFile();
        }
    };
    aggiornaStatoFile();

    fileInput?.addEventListener('change', () => void verificaFile());

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (invioInCorso) return;

        pulisciErroriForm(form);
        mostraEsito(esitoEl, '');

        const file = fileInput?.files?.[0];
        if (file && file !== fileVerificato) return;
        if (!file) {
            const msg = 'Seleziona un file CSV UTF-8 prima di avviare l’importazione.';
            mostraEsito(esitoEl, msg, { errore: true });
            impostaErroreCampo(fileInput, msg);
            return;
        }
        if (file.size > DIMENSIONE_MASSIMA_CSV) {
            const msg = 'Il file CSV può pesare al massimo 1 MB. Nessuna riga è stata importata.';
            mostraEsito(esitoEl, msg, { errore: true });
            impostaErroreCampo(fileInput, msg);
            return;
        }

        const corpo = new FormData();
        corpo.append('file', file, file.name);

        invioInCorso = true;
        aggiornaStatoFile();
        if (fileInput) fileInput.disabled = true;
        mostraEsito(esitoEl, 'Importazione in corso…');

        let risultato = null;
        try {
            risultato = await api('/api/opt/importazioni', {
                method: 'POST',
                body: corpo
            });
        } catch (causa) {
            if (causa instanceof ErroreHttp) {
                const dettaglio = causa.messaggioServer || causa.message;
                if (causa.stato === 400 || causa.stato === 413) {
                    const msg = `${dettaglio} Nessuna riga è stata importata.`;
                    mostraEsito(esitoEl, msg, { errore: true });
                    impostaErroreCampo(fileInput, msg);
                    rapportoEl.hidden = true;
                    rapportoEl.replaceChildren();
                } else if (causa.stato === 401 || causa.stato === 403) {
                    mostraEsito(esitoEl, causa.message, { errore: true, mostraLogin: causa.stato === 401 });
                } else {
                    mostraEsito(
                        esitoEl,
                        'Risposta non confermata dal server durante l’importazione: l’esito è incerto. Verifica l’elenco Account prima di ripetere il caricamento.',
                        { errore: true }
                    );
                    await Promise.resolve(onMutazioneConfermata?.()).catch(ripiega(ACCOUNT_NON_AGGIORNATI));
                }
            } else {
                mostraEsito(
                    esitoEl,
                    'Connessione interrotta durante l’importazione: l’esito è incerto. Verifica l’elenco Account prima di ripetere il caricamento.',
                    { errore: true }
                );
                await Promise.resolve(onMutazioneConfermata?.()).catch(ripiega(ACCOUNT_NON_AGGIORNATI));
            }
            return;
        } finally {
            invioInCorso = false;
            fileVerificato = null;
            if (fileInput) fileInput.disabled = false;
            aggiornaStatoFile();
        }

        const righe = Array.isArray(risultato?.righe) ? risultato.righe : [];
        mostraEsito(esitoEl, riepilogoConteggi(righe));
        renderReport(rapportoEl, righe);
        form.reset();
        mostraNomeFile(null);
        scriviPassoControllo(TESTO_PASSO_CONTROLLO);
        aggiornaStatoFile();

        const haMutazioni = righe.some(voce => voce?.esito === 'CREATA' || voce?.esito === 'AGGIORNATA');
        if (haMutazioni) {
            try {
                await onMutazioneConfermata?.();
            } catch (causa) {
                registraErrore(ACCOUNT_NON_AGGIORNATI, causa);
                mostraEsito(
                    esitoEl,
                    `${riepilogoConteggi(righe)} Elenco Account non aggiornato automaticamente: ricarica la pagina se necessario.`
                );
            }
        }
    });
}
