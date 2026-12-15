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

/** Il comune è già disponibile nel modulo di creazione, anche se il CSV usava un codice ISTAT. */
function nomiComuni() {
    const opzioni = document.getElementById('nuova-opt-comune')?.options ?? [];
    return new Map(Array.from(opzioni, o => [o.value, o.dataset.nome || o.textContent]));
}

/** I valori sono sempre testo, anche se una cella del file contiene markup. */
function campoConfrontato(titolo, valori, descrivi = valore => valore) {
    const campo = el('div', null, 'csv-campo');
    const nome = el('strong', titolo);
    if (valori.attuale === valori.nelFile) nome.append(' · nessuna modifica');
    const coppia = el('dl');
    for (const [etichetta, valore] of [['Attuale in PICUS', valori.attuale], ['Nel file', valori.nelFile]]) {
        const colonna = el('div');
        colonna.append(el('dt', etichetta), el('dd', descrivi(valore)));
        coppia.append(colonna);
    }
    campo.append(nome, coppia);
    return campo;
}

/** La modifica dell'email rimane distinta dai due campi che il Banco può importare. */
function mostraConfronto(cella, confronto, comuni) {
    const comune = codice => comuni.get(codice) ?? codice;
    cella.append(el('strong', confronto.codiceStruttura, 'csv-codice'),
        campoConfrontato('Denominazione', confronto.nome),
        campoConfrontato('Comune', confronto.comune, comune));
    if (confronto.rimuoveSede) {
        cella.append(el('p', 'Attenzione. Il cambio di comune rimuoverà indirizzo e coordinate della sede registrata.', 'csv-avviso'));
    }
    if (confronto.email) {
        cella.append(campoConfrontato('Email · da gestire separatamente', confronto.email),
            el('p', 'L’importazione conserva l’email attuale. Per cambiarla apri il dettaglio dell’account.', 'csv-avviso'));
    }
}

function renderReport(rapportoEl, righe, etichette = ETICHETTE_ESITO, confronti = {}) {
    if (!rapportoEl) return;
    const comuni = nomiComuni();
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
        cellaMotivi.append(el('span', 'Motivi e segnalazioni', 'cell-label'));
        const confronto = confronti[numero];
        if (confronto && (esitoCode === 'AGGIORNATA' || esitoCode === 'INVARIATA')) {
            mostraConfronto(cellaMotivi, confronto, comuni);
        } else {
            cellaMotivi.append(el('span', motivi));
        }

        riga.append(cellaRiga, cellaEsito, cellaMotivi);
        return listRow(riga, {
            text: `Riga ${numero} ${etichette[esitoCode] || esitoCode} ${cellaMotivi.textContent}`,
            filters: { esito: esitoCode },
            data: voce
        });
    });

    rapportoEl.hidden = false;
    renderList(rapportoEl, rows, {
        searchLabel: 'Cerca nel report CSV',
        placeholder: 'Riga, esito o segnalazione',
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

const conteggio = (numero, singolare, plurale) => numero + ' ' + (numero === 1 ? singolare : plurale);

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
    let testo = `Su ${conteggio(righe.length, 'riga', 'righe')}: ${conteggio(totali.CREATA, 'nuova', 'nuove')}, `
        + `${totali.AGGIORNATA} da aggiornare, ${conteggio(totali.INVARIATA, 'invariata', 'invariate')}, `
        + `${totali.SCARTATA} con errori.`;
    if (!daImportare) {
        testo += totali.SCARTATA ? ' Non c’è niente da importare. Correggi il file e caricalo di nuovo.'
            : ' Non c’è niente da importare.';
    }
    return { testo, daImportare };
}

function riepilogoConteggi(righe) {
    if (!Array.isArray(righe) || righe.length === 0) {
        return 'File elaborato: nessuna riga dati presente.';
    }
    const totali = contaEsiti(righe);
    return `Importazione completata su ${conteggio(righe.length, 'riga', 'righe')}: `
        + [conteggio(totali.CREATA, 'creata', 'create'), conteggio(totali.AGGIORNATA, 'aggiornata', 'aggiornate'),
            conteggio(totali.INVARIATA, 'invariata', 'invariate'), conteggio(totali.SCARTATA, 'scartata', 'scartate')].join(', ') + '.';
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
 * Modulo Banco di importazione CSV, per le organizzazioni partner (#200) e per gli operatori: ogni file scelto si
 * controlla subito, senza registrare nulla, e solo un file controllato con righe da importare si può importare.
 */
class ImportazioneCsv {
    constructor(form, rapporto, rotta, onMutazioneConfermata) {
        this.form = form;
        this.rapporto = rapporto;
        this.rotta = rotta;
        this.onMutazioneConfermata = onMutazioneConfermata;
        this.campoFile = form.querySelector('input[type="file"][name="file"]') || form.querySelector('input[type="file"]');
        this.invio = form.querySelector('button[type="submit"]');
        this.annulla = form.querySelector('[data-csv-annulla]');
        this.esito = form.querySelector('.picus-esito');
        this.passo = form.querySelector('[data-csv-passo]');
        this.nomeFile = form.querySelector('[data-nome-file]');
        this.invioInCorso = false;
        /** File e identificativo del confronto mostrato in questa scheda. */
        this.verifica = null;
        /** Controlli del file: uno nuovo annulla il precedente, la cui risposta arriverebbe tardi. */
        this.controlli = new LetturaRecente();
    }

    get file() {
        return this.campoFile?.files?.[0];
    }

    aggiornaStatoFile() {
        const { file } = this;
        if (this.invio) this.invio.disabled = this.invioInCorso || !file || file !== this.verifica?.file;
        if (this.annulla) this.annulla.hidden = this.invioInCorso || !file;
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

    /** Interrompe anche una verifica in corso, senza inviare il file alla rotta di conferma. */
    annullaControllo() {
        if (this.invioInCorso) return;
        this.controlli.annulla();
        this.verifica = null;
        this.form.reset();
        this.mostraNomeFile(null);
        pulisciErroriForm(this.form);
        this.nascondiRapporto();
        this.scriviPasso(TESTO_PASSO_CONTROLLO);
        this.aggiornaStatoFile();
        mostraEsito(this.esito, 'Controllo annullato. Nessuna modifica salvata.');
        this.campoFile.focus();
    }

    /** Controlla il file scelto senza registrare nulla e mostra che cosa succederebbe a ogni riga. */
    async verificaFile() {
        const controllo = this.controlli.avvia();
        this.verifica = null;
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
            // Due schede possono aver controllato lo stesso file prima e dopo una modifica della sede.
            const headers = { 'X-Picus-Controllo-CSV': crypto.randomUUID() };
            const risultato = await api(this.rotta + '/verifica',
                { method: 'POST', body: corpoConFile(file), headers, signal: controllo.signal });
            if (controllo.attuale()) this.mostraVerifica(risultato, { file, headers });
        } catch (causa) {
            if (controllo.attuale()) this.verificaNonRiuscita(causa);
        } finally {
            if (controllo.attuale()) this.aggiornaStatoFile();
        }
    }

    mostraVerifica(risultato, verifica) {
        const righe = Array.isArray(risultato?.righe) ? risultato.righe : [];
        const { testo, daImportare } = riepilogoVerifica(righe);
        const confronti = risultato?.confronti ?? {};
        const modifiche = Object.values(confronti);
        const note = [testo];
        if (modifiche.some(c => c.rimuoveSede)) note.push('Verifica le sedi che verranno rimosse.');
        if (modifiche.some(c => c.email)) note.push('Le email diverse vanno corrette dal dettaglio dell’account.');
        this.scriviPasso(note.join(' '));
        if (righe.length) this.rendiRapporto(righe, ETICHETTE_PREVISTE, confronti);
        this.verifica = daImportare ? verifica : null;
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
        if (file && file !== this.verifica?.file) return;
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
            risultato = await api(this.rotta,
                { method: 'POST', body: corpoConFile(file), headers: this.verifica.headers });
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
        if (!inCorso) this.verifica = null;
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

    /**
     * Il rapporto appartiene alla modalità CSV: se la risposta arriva dopo il passaggio a «Uno alla volta» resta
     * nascosto, e lo mostra di nuovo la scelta della modalità al rientro.
     */
    rendiRapporto(...dati) {
        renderReport(this.rapporto, ...dati);
        this.rapporto.hidden = this.form.hidden;
    }

    /** Mostra il rapporto, riporta il modulo all'inizio e, se qualcosa è cambiato, rilegge l'elenco Account. */
    async mostraImportazione(righe) {
        mostraEsito(this.esito, riepilogoConteggi(righe));
        this.rendiRapporto(righe);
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
        this.annulla?.addEventListener('click', () => this.annullaControllo());
        this.form.addEventListener('submit', evento => {
            evento.preventDefault();
            return this.importa();
        });
    }
}

/** Collega un modulo di importazione CSV della pagina, una volta sola. */
function collegaImportazione(idForm, idRapporto, rotta, onMutazioneConfermata) {
    const form = document.getElementById(idForm);
    const rapporto = document.getElementById(idRapporto);
    if (!form || !rapporto || form.dataset?.importazioneAttiva === 'true') return;
    if (form.dataset) form.dataset.importazioneAttiva = 'true';
    new ImportazioneCsv(form, rapporto, rotta, onMutazioneConfermata).collega();
}

/** Collega il modulo Banco di importazione CSV delle organizzazioni partner (#200), una volta sola. */
export function initImportazioneOpt({ onMutazioneConfermata } = {}) {
    collegaImportazione('csv', 'rapporto-csv', '/api/opt/importazioni', onMutazioneConfermata);
}

/** Collega il modulo Banco di importazione CSV degli operatori, in «Nuovo operatore», una volta sola. */
export function initImportazioneOperatori({ onMutazioneConfermata } = {}) {
    collegaImportazione('csv-operatori', 'rapporto-csv-operatori', '/api/operatori/importazioni', onMutazioneConfermata);
}
