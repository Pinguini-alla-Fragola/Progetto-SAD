import { api, ErroreHttp } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { el } from './dom.js';
import { messaggioRete, mostraEsito, pulisciErroriForm } from './esiti-form.js';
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

/** Esito incerto dopo un errore del server o della rete: l'elenco Account dice che cosa è stato importato. */
const ESITO_INCERTO_SERVER = 'Risposta non confermata dal server durante l’importazione: l’esito è incerto. '
    + 'Verifica l’elenco Account prima di ripetere il caricamento.';
const ESITO_INCERTO_RETE = messaggioRete('L’esito dell’importazione è incerto: '
    + 'verifica l’elenco Account prima di ripetere il caricamento.');

/** {@return il messaggio che ferma l'importazione prima dell'invio: file assente o troppo grande; null se si può inviare} */
function erroreFile(file) {
    if (!file) return 'Seleziona un file CSV UTF-8 prima di avviare l’importazione.';
    if (file.size > DIMENSIONE_MASSIMA_CSV) return 'Il file CSV può pesare al massimo 1 MB. Nessuna riga è stata importata.';
    return null;
}

/** {@return corpo multipart con il file scelto} */
function corpoConFile(file) {
    const corpo = new FormData();
    corpo.append('file', file, file.name);
    return corpo;
}

/** {@return se l'importazione ha creato o aggiornato almeno un'organizzazione} */
const conModifiche = righe => righe.some(voce => voce?.esito === 'CREATA' || voce?.esito === 'AGGIORNATA');

/**
 * Modulo Banco di importazione CSV delle organizzazioni partner (#200): ogni file scelto si controlla subito, senza
 * registrare nulla, e solo un file controllato con righe da importare si può importare.
 */
class ImportazioneOpt {
    constructor(form, rapporto, onMutazioneConfermata) {
        this.form = form;
        this.rapporto = rapporto;
        this.onMutazioneConfermata = onMutazioneConfermata;
        this.campoFile = form.querySelector('input[type="file"][name="file"]') || form.querySelector('input[type="file"]');
        this.invio = form.querySelector('button[type="submit"]');
        this.esito = form.querySelector('.picus-esito');
        this.passo = form.querySelector('#csv-file-pronto');
        this.nomeFile = form.querySelector('[data-nome-file]');
        this.invioInCorso = false;
        /** File controllato con righe da importare: solo questo si può importare. */
        this.fileVerificato = null;
        /** Controlli del file: uno nuovo annulla il precedente, la cui risposta arriverebbe tardi. */
        this.controlli = new LetturaRecente();
    }

    get file() {
        return this.campoFile?.files?.[0];
    }

    aggiornaStatoFile() {
        const { file } = this;
        if (this.invio) this.invio.disabled = this.invioInCorso || !file || file !== this.fileVerificato;
    }

    /** Il campo file è invisibile sopra la zona: il nome del file scelto si legge qui. */
    mostraNomeFile(file) {
        if (!this.nomeFile) return;
        this.nomeFile.textContent = file?.name ?? '';
        this.nomeFile.hidden = !file;
    }

    scriviPasso(testo) {
        if (this.passo) this.passo.textContent = testo;
    }

    nascondiRapporto() {
        this.rapporto.hidden = true;
        this.rapporto.replaceChildren();
    }

    /** Controlla il file scelto senza registrare nulla e mostra che cosa succederebbe a ogni riga. */
    async verificaFile() {
        const controllo = this.controlli.avvia();
        this.fileVerificato = null;
        pulisciErroriForm(this.form);
        mostraEsito(this.esito, '');
        this.nascondiRapporto();
        this.aggiornaStatoFile();
        const { file } = this;
        this.mostraNomeFile(file);
        if (!file || file.size > DIMENSIONE_MASSIMA_CSV) {
            this.scriviPasso(TESTO_PASSO_CONTROLLO);
            if (file) impostaErroreCampo(this.campoFile, 'Il file CSV può pesare al massimo 1 MB.');
            return;
        }
        this.scriviPasso('Controllo del file in corso…');
        try {
            const risultato = await api('/api/opt/importazioni/verifica',
                { method: 'POST', body: corpoConFile(file), signal: controllo.signal });
            if (controllo.attuale()) this.mostraVerifica(risultato, file);
        } catch (causa) {
            if (controllo.attuale()) this.verificaNonRiuscita(causa);
        } finally {
            if (controllo.attuale()) this.aggiornaStatoFile();
        }
    }

    mostraVerifica(risultato, file) {
        const righe = Array.isArray(risultato?.righe) ? risultato.righe : [];
        const { testo, daImportare } = riepilogoVerifica(righe);
        this.scriviPasso(testo);
        if (righe.length) renderReport(this.rapporto, righe, ETICHETTE_PREVISTE);
        this.fileVerificato = daImportare ? file : null;
    }

    verificaNonRiuscita(causa) {
        this.scriviPasso(TESTO_PASSO_CONTROLLO);
        if (causa instanceof ErroreHttp && (causa.stato === 400 || causa.stato === 413)) {
            impostaErroreCampo(this.campoFile, causa.messaggioServer || causa.message);
            return;
        }
        mostraEsito(this.esito, causa instanceof ErroreHttp ? causa.message
            : 'Connessione non disponibile: il file non è stato controllato. Riprova.', { errore: true });
    }

    /** Importa il file controllato; un file diverso da quello controllato non parte. */
    async importa() {
        if (this.invioInCorso) return;
        pulisciErroriForm(this.form);
        mostraEsito(this.esito, '');
        const { file } = this;
        if (file && file !== this.fileVerificato) return;
        const errore = erroreFile(file);
        if (errore) {
            mostraEsito(this.esito, errore, { errore: true });
            impostaErroreCampo(this.campoFile, errore);
            return;
        }
        this.occupa(true);
        mostraEsito(this.esito, 'Importazione in corso…');
        let risultato;
        try {
            risultato = await api('/api/opt/importazioni', { method: 'POST', body: corpoConFile(file) });
        } catch (causa) {
            await this.importazioneNonRiuscita(causa);
            return;
        } finally {
            this.occupa(false);
        }
        await this.mostraImportazione(Array.isArray(risultato?.righe) ? risultato.righe : []);
    }

    /** Durante l'invio file e pulsante sono fermi; alla fine il file va scelto e controllato di nuovo. */
    occupa(inCorso) {
        this.invioInCorso = inCorso;
        if (!inCorso) this.fileVerificato = null;
        if (this.campoFile) this.campoFile.disabled = inCorso;
        this.aggiornaStatoFile();
    }

    /**
     * Un file rifiutato (400, 413) non ha importato nulla; con sessione o permessi mancanti lo dice il messaggio di
     * sempre. Ogni altro errore lascia l'esito incerto: si rilegge l'elenco Account.
     */
    async importazioneNonRiuscita(causa) {
        const stato = causa instanceof ErroreHttp ? causa.stato : null;
        if (stato === 400 || stato === 413) {
            const messaggio = `${causa.messaggioServer || causa.message} Nessuna riga è stata importata.`;
            mostraEsito(this.esito, messaggio, { errore: true });
            impostaErroreCampo(this.campoFile, messaggio);
            this.nascondiRapporto();
            return;
        }
        if (stato === 401 || stato === 403) {
            mostraEsito(this.esito, causa.message, { errore: true, mostraLogin: stato === 401 });
            return;
        }
        mostraEsito(this.esito, stato ? ESITO_INCERTO_SERVER : ESITO_INCERTO_RETE, { errore: true });
        await Promise.resolve(this.onMutazioneConfermata?.()).catch(ripiega(ACCOUNT_NON_AGGIORNATI));
    }

    /** Mostra il rapporto, riporta il modulo all'inizio e, se qualcosa è cambiato, rilegge l'elenco Account. */
    async mostraImportazione(righe) {
        mostraEsito(this.esito, riepilogoConteggi(righe));
        renderReport(this.rapporto, righe);
        this.form.reset();
        this.mostraNomeFile(null);
        this.scriviPasso(TESTO_PASSO_CONTROLLO);
        this.aggiornaStatoFile();
        if (!conModifiche(righe)) return;
        try {
            await this.onMutazioneConfermata?.();
        } catch (causa) {
            registraErrore(ACCOUNT_NON_AGGIORNATI, causa);
            mostraEsito(this.esito,
                `${riepilogoConteggi(righe)} Elenco Account non aggiornato automaticamente: ricarica la pagina se necessario.`);
        }
    }

    collega() {
        const campi = this.form.querySelector('fieldset.campi-form');
        if (campi) campi.disabled = false;
        this.aggiornaStatoFile();
        this.campoFile?.addEventListener('change', () => void this.verificaFile());
        this.form.addEventListener('submit', evento => {
            evento.preventDefault();
            return this.importa();
        });
    }
}

/** Collega il modulo Banco di importazione CSV delle organizzazioni partner (#200), una volta sola. */
export function initImportazioneOpt({ onMutazioneConfermata } = {}) {
    const form = document.getElementById('csv');
    const rapporto = document.getElementById('rapporto-csv');
    if (!form || !rapporto || form.dataset?.importazioneAttiva === 'true') return;
    if (form.dataset) form.dataset.importazioneAttiva = 'true';
    new ImportazioneOpt(form, rapporto, onMutazioneConfermata).collega();
}
