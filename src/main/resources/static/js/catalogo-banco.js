import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { el } from './dom.js';
import { messaggioErrore, messaggioRete, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { confermaOperazione } from './conferma.js';
import { EVENTI, pubblica } from './eventi-area.js';
import { LetturaRecente } from './lettura-recente.js';
import { chiudiConClicSulVelo } from './pannello-laterale.js';

const URL_CATALOGO = '/api/catalogo/misure/tutte';

const MAPPA_CAMPI_NUOVA = {
    nome: 'titolo',
    descrizione: 'descrizione',
    erogabileADistanza: 'remoto'
};

/** Su un conflitto il server spiega che cosa è cambiato nel catalogo: il suo testo vale più del ripiego. */
function messaggioCatalogo(causa, ripiego) {
    return messaggioErrore(causa, { ripiego, preferisciServerSu409: true });
}

function creaCampoInput(etichetta, nome, valore, maxLength, tipo = 'text', esteso = false) {
    const label = el('label', etichetta, esteso ? 'campo campo-esteso' : 'campo');
    let control;
    if (tipo === 'textarea') {
        control = document.createElement('textarea');
        control.rows = 3;
    } else {
        control = document.createElement('input');
        control.type = tipo;
    }
    control.className = 'form-control';
    control.name = nome;
    control.maxLength = maxLength;
    control.value = valore ?? '';
    label.append(control);
    return { label, control };
}

function icona(nome) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    const uso = document.createElementNS('http://www.w3.org/2000/svg', 'use');
    uso.setAttribute('href', '/img/icons.svg#' + nome);
    svg.append(uso);
    return svg;
}

/** Una scelta sì/no del pannello: titolo e spiegazione a sinistra, interruttore a destra. */
function creaInterruttore(etichetta, spiegazione, nome, checked) {
    const label = el('label', null, 'scelta-pannello');
    const testi = el('span', null, 'scelta-pannello-testo');
    testi.append(el('strong', etichetta), el('span', spiegazione));
    const input = document.createElement('input');
    input.type = 'checkbox';
    input.name = nome;
    input.className = 'leva-casella';
    input.setAttribute('role', 'switch');
    input.checked = Boolean(checked);
    label.append(testi, input);
    return { label, input };
}

/** Il dialog delle altre conferme: annullare o chiudere lascia la misura attiva. */
function confermaDisattivazione(codice) {
    return confermaOperazione({
        titolo: `Disattivare la misura ${codice}?`,
        testo: 'Non sarà più selezionabile per nuove richieste o nuovi operatori.',
        azione: 'Disattiva',
        pericolo: true
    });
}

/** Il codice resta entro i 10 caratteri che il server ammette: la M e al massimo nove cifre. */
const NUMERO_MASSIMO = 999_999_999;

/**
 * Il codice dopo il più alto della serie M01, M02…, contando anche le misure disattivate. Se il più alto è già
 * M999999999, il primo della serie ancora libero (#488).
 */
export function prossimoCodice(misure) {
    const numeri = misure.map(misura => /^M(\d+)$/i.exec(misura.dati.codice)?.[1]).filter(Boolean).map(Number);
    const codice = numero => 'M' + String(numero).padStart(2, '0');
    const successivo = Math.max(0, ...numeri) + 1;
    if (successivo <= NUMERO_MASSIMO) return codice(successivo);
    const usati = new Set(misure.map(misura => String(misura.dati.codice).toUpperCase()));
    let libero = 1;
    while (usati.has(codice(libero))) libero++;
    return codice(libero);
}

const TENTATIVI_CODICE = 3;

/** Crea la misura con il prossimo codice. Se un altro utente lo ha appena usato, rilegge il catalogo e riprova. */
export async function creaMisuraConCodice(dati, chiama = api) {
    for (let tentativo = 1; ; tentativo++) {
        const codice = prossimoCodice(await chiama('/api/catalogo/misure/tutte'));
        try {
            return await chiama('/api/catalogo/misure', { method: 'POST', body: { codice, ...dati } });
        } catch (causa) {
            if (causa?.stato !== 409 || tentativo === TENTATIVI_CODICE) throw causa;
        }
    }
}

/** Codice, titolo, descrizione, modalità e stato di una misura, nella riga dell'elenco. */
function intestazioneMisura(misura) {
    const codice = el('span', misura.dati.codice, 'misura-codice');
    const identita = el('div');
    identita.className = 'misura-identita';
    identita.append(el('strong', misura.dati.nome));
    if (misura.dati.descrizione) identita.append(el('p', misura.dati.descrizione, 'misura-descrizione'));
    const modalita = el('span', misura.dati.erogabileADistanza ? 'Anche a distanza' : 'In presenza', 'misura-modalita');
    modalita.dataset.remota = String(Boolean(misura.dati.erogabileADistanza));
    const badge = el(
        'span',
        misura.attiva ? 'Attiva' : 'Disattivata',
        'badge-stato ' + (misura.attiva ? 'badge-confermata' : 'badge-annullata')
    );
    return { codice, identita, modalita, badge };
}

function pulsanteAzione(testo, classe, tipo, azione) {
    const btn = el('button', testo, classe);
    btn.type = tipo;
    btn.dataset.azione = azione;
    return btn;
}

/**
 * Modulo di modifica di una misura, con i valori della bozza in corso, in un pannello che si apre da destra: l'elenco
 * resta visibile dietro. Il pannello è un dialog modale, quindi Esc e il focus intrappolato li gestisce il browser;
 * un clic sul velo lo chiude come «Annulla».
 */
function editorMisura(misura, bozza, aperto) {
    const pannello = el('dialog', null, 'pannello-laterale');
    const idTitolo = `pannello-misura-${misura.id}`;
    pannello.setAttribute('aria-labelledby', idTitolo);
    pannello.dataset.aperto = String(Boolean(aperto));
    const testa = el('header', null, 'pannello-laterale-testa');
    const titoli = el('div');
    const titolo = el('h2', 'Modifica la misura');
    titolo.id = idTitolo;
    titoli.append(titolo, el('p', `${misura.dati.codice} · ${misura.dati.nome}`));
    const btnChiudi = pulsanteAzione('', 'btn btn-ghost btn-icona', 'button', 'chiudi');
    btnChiudi.setAttribute('aria-label', 'Chiudi senza salvare');
    btnChiudi.append(icona('close'));
    testa.append(titoli, btnChiudi);

    const editor = el('form', null, 'catalog-editor pannello-laterale-modulo');
    editor.noValidate = true;
    const corpo = el('div', null, 'pannello-laterale-corpo');
    const fCodice = creaCampoInput('Codice', 'codice', bozza.codice, 10);
    const fNome = creaCampoInput('Titolo', 'nome', bozza.nome, 255);
    fNome.control.dataset.characterCount = '';
    const fDesc = creaCampoInput('Descrizione', 'descrizione', bozza.descrizione, 255, 'textarea');
    fDesc.control.rows = 4;
    // Il server conta i caratteri Unicode: un'emoji vale uno anche nel limite del modulo.
    fNome.control.dataset.caratteriUnicode = '';
    fDesc.control.dataset.caratteriUnicode = '';
    const scelte = el('div', null, 'scelte-pannello');
    const fRemoto = creaInterruttore('Anche a distanza', 'Si può erogare da remoto.', 'erogabileADistanza',
        bozza.erogabileADistanza);
    const fAttiva = creaInterruttore('Attiva', 'Si può scegliere nelle nuove richieste e per i nuovi operatori.',
        'attiva', bozza.attiva);
    scelte.append(fRemoto.label, fAttiva.label);
    corpo.append(fCodice.label, fNome.label, fDesc.label, scelte);
    const editorAzioni = el('footer', null, 'pannello-laterale-piede');
    const btnSalva = pulsanteAzione('Salva le modifiche', 'btn btn-primary', 'submit', 'salva');
    const btnAnnulla = pulsanteAzione('Annulla', 'btn btn-secondary', 'button', 'annulla');
    const esitoEditor = el('p', '', 'picus-esito');
    esitoEditor.setAttribute('role', 'status');
    editorAzioni.append(btnSalva, btnAnnulla, esitoEditor);
    editor.append(corpo, editorAzioni);
    pannello.append(testa, editor);
    return { pannello, editor, btnSalva, btnAnnulla, btnChiudi, esitoEditor };
}

/** Errore dell'ultimo salvataggio sul modulo: messaggio accanto ai pulsanti e campi segnati. */
function mostraErroreEditor(editor, esitoEditor, { testo, campi }) {
    esitoEditor.classList.add('picus-errore');
    esitoEditor.textContent = testo;
    mostraErroriForm(editor, campi);
}

const valoriEditor = form => ({
    codice: form.elements.codice.value,
    nome: form.elements.nome.value,
    descrizione: form.elements.descrizione.value,
    erogabileADistanza: Boolean(form.elements.erogabileADistanza.checked),
    attiva: Boolean(form.elements.attiva.checked)
});

/**
 * Catalogo delle misure nella dashboard del Banco: elenco con modifica in linea, disattivazione e creazione.
 * L'elenco si rilegge da solo quando un altro account del Banco cambia una misura. Le bozze delle modifiche
 * sopravvivono ai ridisegni dell'elenco; il focus torna dove si trovava.
 */
class CatalogoBanco {
    constructor({ lista, esitoLista, formNuova, conferma = confermaDisattivazione, segui = iscrivi }) {
        Object.assign(this, { lista, esitoLista, formNuova, conferma, segui });
        this.esitoNuova = document.getElementById('nuova-misura-esito') || formNuova.querySelector('.picus-esito');
        this.misure = [];
        this.letture = new LetturaRecente();
        this.modificaApertaId = null;
        this.bozze = new Map();
        /** Errori dell'ultimo salvataggio non riuscito, per misura: restano sul modulo anche dopo un ridisegno. */
        this.erroriEditor = new Map();
        /** Misura con il salvataggio in corso: fino alla risposta l'elenco non si ridisegna e il pannello resta. */
        this.salvataggioCorrente = null;
        this.ridisegnoRinviato = false;
        this.primaLettura = true;
        this.inCaricamento = false;
        this.creazioneInCorso = false;
    }

    catturaFocus() {
        const attivo = document.activeElement;
        if (!attivo || !this.lista.contains(attivo)) return null;
        if (attivo.id === 'catalogo-lista-search') return { search: true };
        const riga = attivo.closest?.('[data-misura-id]');
        if (!riga) return null;
        const misuraId = Number(riga.dataset.misuraId);
        if (attivo.dataset?.azione) return { misuraId, azione: attivo.dataset.azione };
        if (attivo.name) return { misuraId, campo: attivo.name };
        return { misuraId, azione: 'modifica' };
    }

    destinazioneFocus(target) {
        if (target.search) return document.getElementById('catalogo-lista-search');
        if (target.misuraId == null) return null;
        const righe = this.lista.querySelectorAll('[data-misura-id]');
        const riga = Array.from(righe).find(r => String(r.dataset?.misuraId) === String(target.misuraId));
        if (!riga || riga.hidden || riga.closest?.('[hidden]')) return null;
        if (target.campo) return riga.querySelector(`[name="${target.campo}"]`);
        if (target.azione) return riga.querySelector(`[data-azione="${target.azione}"]`);
        return null;
    }

    /** Il focus torna sul controllo di prima; se è sparito, sulla ricerca o sul titolo della vista. */
    ripristinaFocus(target) {
        if (!target) return;
        const focusabile = nodo => Boolean(nodo && !nodo.hidden && !nodo.disabled && !nodo.closest?.('[hidden]'));
        let destinazione = this.destinazioneFocus(target);
        if (!focusabile(destinazione)) {
            const ricerca = document.getElementById('catalogo-lista-search');
            destinazione = focusabile(ricerca) ? ricerca : this.titolo();
        }
        if (focusabile(destinazione)) destinazione.focus({ preventScroll: true });
    }

    titolo() {
        const titolo = this.lista.closest?.('[role="tabpanel"]')?.querySelector('h2') ?? null;
        if (titolo) titolo.tabIndex = -1;
        return titolo;
    }

    focusInternoOPagina() {
        const attivo = document.activeElement;
        return !attivo || attivo === document.body || this.lista.contains(attivo);
    }

    mostraEsito(testo, { errore = false, mostraLogin = false, azioneRiprova = null } = {}) {
        const esito = this.esitoLista;
        esito.classList.toggle('picus-errore', errore);
        esito.replaceChildren();
        if (testo) esito.append(document.createTextNode(testo));
        if (azioneRiprova) {
            const btn = el('button', 'Riprova', 'btn btn-secondary btn-sm');
            btn.type = 'button';
            btn.addEventListener('click', azioneRiprova);
            esito.append(' ', btn);
        }
        if (mostraLogin) {
            const link = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
            link.href = '/login';
            esito.append(' ', link);
        }
    }

    /** La bozza conserva lo stato letto all'apertura: è quello che il server confronta con lo stato salvato. */
    salvaBozza(misura, form, attivaLetta = this.bozzaDi(misura).attivaLetta) {
        this.bozze.set(misura.id, { ...valoriEditor(form), attivaLetta });
    }

    bozzaDi(misura) {
        return this.bozze.get(misura.id) || {
            codice: misura.dati.codice,
            nome: misura.dati.nome,
            descrizione: misura.dati.descrizione ?? '',
            erogabileADistanza: Boolean(misura.dati.erogabileADistanza),
            attiva: Boolean(misura.attiva),
            attivaLetta: Boolean(misura.attiva)
        };
    }

    /**
     * Salvataggio della modifica; disattivare una misura attiva chiede conferma. Con i dati parte lo stato letto
     * all'apertura: se un'altra sessione lo ha cambiato nel frattempo, il server non lo riporta indietro (#487).
     */
    collegaEditor(misura, { pannello, editor, btnSalva, btnAnnulla, btnChiudi, esitoEditor }) {
        editor.addEventListener('input', () => this.salvaBozza(misura, editor));
        editor.addEventListener('change', () => this.salvaBozza(misura, editor));
        // Finché il salvataggio è in corso nessun percorso chiude il pannello: l'esito del PUT riguarda questa modifica
        // e non deve chiudere o sovrascrivere una bozza aperta dopo.
        const annulla = () => {
            if (this.salvataggioInCorso) return;
            this.modificaApertaId = null;
            this.bozze.delete(misura.id);
            this.erroriEditor.delete(misura.id);
            this.mostra({ misuraId: misura.id, azione: 'modifica' });
        };
        btnAnnulla.addEventListener('click', annulla);
        btnChiudi.addEventListener('click', annulla);
        // Esc e un clic fuori dal pannello lo chiudono come «Annulla»: l'elenco si ridisegna e il focus torna su
        // «Modifica».
        pannello.addEventListener('cancel', event => {
            event.preventDefault();
            annulla();
        });
        chiudiConClicSulVelo(pannello, annulla);
        editor.addEventListener('submit', async event => {
            event.preventDefault();
            if (this.salvataggioInCorso) return;
            const { attivaLetta } = this.bozzaDi(misura);
            const payload = { ...valoriEditor(editor), attivaLetta };
            // Ogni invio ha il suo contrassegno: solo chi ha preso il blocco può rilasciarlo, anche se nel frattempo
            // è partito un altro salvataggio della stessa misura.
            const operazione = Symbol(misura.id);
            this.salvataggioCorrente = operazione;
            if (attivaLetta && !payload.attiva && !await this.conferma(misura.dati.codice)) {
                this.concludiSalvataggio(operazione);
                return;
            }
            this.erroriEditor.delete(misura.id);
            btnSalva.disabled = btnAnnulla.disabled = btnChiudi.disabled = true;
            pulisciErroriForm(editor);
            esitoEditor.classList.remove('picus-errore');
            esitoEditor.textContent = 'Salvataggio in corso…';
            try {
                const aggiornata = await api(`/api/catalogo/misure/${encodeURIComponent(misura.id)}`, { method: 'PUT', body: payload });
                this.bozze.delete(misura.id);
                this.modificaApertaId = null;
                this.concludiSalvataggio(operazione, false);
                this.applicaAggiornamento(aggiornata, this.focusInternoOPagina() ? { misuraId: aggiornata.id, azione: 'modifica' } : null);
                await this.aggiornaDopoSalvataggio(`Misura ${aggiornata.dati.codice} aggiornata.`);
            } catch (causa) {
                if (causa?.stato === 409 && causa.campi?.attiva) {
                    // Lo stato salvato è l'opposto di quello letto: il modulo lo mostra e il resto della bozza resta.
                    editor.elements.attiva.checked = !attivaLetta;
                    this.salvaBozza(misura, editor, !attivaLetta);
                } else this.salvaBozza(misura, editor);
                this.erroriEditor.set(misura.id, {
                    testo: messaggioCatalogo(causa, 'Impossibile aggiornare la misura. Riprova.'), campi: causa?.campi
                });
                mostraErroreEditor(editor, esitoEditor, this.erroriEditor.get(misura.id));
            } finally {
                btnSalva.disabled = btnAnnulla.disabled = btnChiudi.disabled = false;
                this.concludiSalvataggio(operazione);
            }
        });
    }

    get salvataggioInCorso() {
        return this.salvataggioCorrente != null;
    }

    /**
     * Fine del salvataggio di una misura. Se intanto è arrivata una rilettura dell'elenco, la mostra ora: la bozza e
     * l'errore del modulo restano, perché il nuovo pannello li riprende. Non fa nulla se il blocco è già stato
     * rilasciato o appartiene a un invio successivo.
     *
     * @param {symbol} operazione il contrassegno dell'invio che termina
     * @param {boolean} [ridisegna] false quando chi chiama ridisegna già l'elenco con la misura salvata
     */
    concludiSalvataggio(operazione, ridisegna = true) {
        if (this.salvataggioCorrente !== operazione) return;
        this.salvataggioCorrente = null;
        const rinviato = this.ridisegnoRinviato;
        this.ridisegnoRinviato = false;
        if (rinviato && ridisegna) this.mostra();
    }

    pulsanteDisattiva(misura, btnModifica) {
        const btnDisattiva = pulsanteAzione('Disattiva', 'btn btn-ghost btn-ghost-danger btn-sm', 'button', 'disattiva');
        let disattivazioneInCorso = false;
        btnDisattiva.addEventListener('click', async () => {
            if (disattivazioneInCorso) return;
            disattivazioneInCorso = true;
            if (!await this.conferma(misura.dati.codice)) {
                disattivazioneInCorso = false;
                return;
            }
            btnDisattiva.disabled = btnModifica.disabled = true;
            this.mostraEsito(`Disattivazione di ${misura.dati.codice} in corso…`);
            try {
                const disattivata = await api(`/api/catalogo/misure/${encodeURIComponent(misura.id)}/disattivazione`, { method: 'POST' });
                if (this.modificaApertaId === misura.id) {
                    this.bozze.delete(misura.id);
                    this.modificaApertaId = null;
                }
                this.applicaAggiornamento(disattivata, this.focusInternoOPagina() ? { misuraId: disattivata.id, azione: 'modifica' } : null);
                await this.aggiornaDopoSalvataggio(`Misura ${disattivata.dati.codice} disattivata per le nuove selezioni.`);
            } catch (causa) {
                this.mostraEsito(messaggioCatalogo(causa, 'Impossibile disattivare la misura. Riprova.'), {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
            } finally {
                disattivazioneInCorso = false;
                btnDisattiva.disabled = btnModifica.disabled = false;
            }
        });
        return btnDisattiva;
    }

    riga(misura) {
        const nodo = el('article', null, 'record');
        nodo.dataset.misuraId = String(misura.id);
        const aperta = this.modificaApertaId === misura.id;
        const { codice, identita, modalita, badge } = intestazioneMisura(misura);
        const btnModifica = pulsanteAzione('Modifica', 'btn btn-secondary btn-sm', 'button', 'modifica');
        btnModifica.setAttribute('aria-haspopup', 'dialog');
        const parti = editorMisura(misura, this.bozzaDi(misura), aperta);
        this.collegaEditor(misura, parti);
        const errore = this.erroriEditor.get(misura.id);
        if (errore) mostraErroreEditor(parti.editor, parti.esitoEditor, errore);
        btnModifica.addEventListener('click', () => {
            this.modificaApertaId = misura.id;
            this.mostra({ misuraId: misura.id, campo: 'codice' });
        });
        if (aperta) nodo.classList.add('record-in-modifica');
        const azioni = el('div', null, 'picus-actions');
        azioni.append(btnModifica);
        if (misura.attiva) azioni.append(this.pulsanteDisattiva(misura, btnModifica));
        const heading = el('div', null, 'record-heading');
        heading.classList.add('misura-riga');
        heading.append(codice, identita, modalita, badge, azioni);
        nodo.append(heading, parti.pannello);
        const statoEtichetta = misura.attiva ? 'Attiva' : 'Disattivata';
        return listRow(nodo, {
            text: [misura.dati.codice, misura.dati.nome, misura.dati.descrizione, statoEtichetta, String(misura.id)].join(' '),
            filters: { stato: statoEtichetta, modalita: misura.dati.erogabileADistanza ? 'Anche a distanza' : 'In presenza' },
            data: misura
        });
    }

    mostra(targetFocus = this.catturaFocus()) {
        const ordinate = [...this.misure].sort((a, b) =>
            String(a.dati.codice).localeCompare(String(b.dati.codice), 'it', { sensitivity: 'base' })
            || a.id - b.id
        );
        renderList(this.lista, ordinate.map(misura => this.riga(misura)), {
            searchLabel: 'Cerca misura',
            placeholder: 'Codice, nome o descrizione',
            filters: [{ key: 'modalita', label: 'Modalità', all: 'Tutte' }, { key: 'stato', label: 'Stato' }],
            columns: ['Codice', 'Misura', 'Modalità', 'Stato', ''],
            showAll: true,
            empty: 'Nessuna misura presente in catalogo.'
        });
        this.apriPannello();
        this.ripristinaFocus(targetFocus);
    }

    /** Dopo ogni disegno dell'elenco riapre il pannello della misura in modifica, se c'è ed è nell'elenco. */
    apriPannello() {
        if (this.modificaApertaId == null) return;
        const pannello = this.lista.querySelector('dialog.pannello-laterale[data-aperto="true"]');
        if (pannello && !pannello.open) pannello.showModal?.();
    }

    applicaAggiornamento(misura, targetFocus = undefined) {
        const idx = this.misure.findIndex(m => m.id === misura.id);
        if (idx >= 0) this.misure[idx] = misura;
        else this.misure.push(misura);
        this.ridisegna(targetFocus);
    }

    /** Ridisegna l'elenco, o lo rinvia alla fine del salvataggio in corso perché il pannello aperto resti lo stesso. */
    ridisegna(targetFocus = undefined) {
        if (this.salvataggioInCorso) this.ridisegnoRinviato = true;
        else this.mostra(targetFocus);
    }

    /**
     * La prima lettura condivide il catalogo già chiesto dagli altri pannelli; le successive sono esplicite e si
     * annullano quando ne parte un'altra.
     */
    leggi(signal, automatica) {
        if (this.primaLettura) return leggiElenco(URL_CATALOGO);
        return api(URL_CATALOGO, { signal, automatica }).then(elenco => {
            ricordaElenco(URL_CATALOGO, elenco);
            return elenco;
        });
    }

    /**
     * Una rilettura automatica (#441) lascia com'è l'esito mostrato, per esempio la conferma di un salvataggio, e
     * se non riesce lascia com'è anche l'elenco già letto; con {@code rilancia} l'errore torna agli aggiornamenti, che
     * ripetono la lettura al ritorno sulla scheda.
     *
     * @returns {Promise<boolean>} false se la lettura non è riuscita; true anche se un'altra lettura l'ha sostituita,
     *     perché l'esito lo mostra quella
     */
    async carica({ messaggioSuccesso = '', automatica = false, rilancia = false } = {}) {
        const lettura = this.letture.avvia();
        const { lista } = this;
        const rilettura = automatica && this.misure.length > 0 && !this.inCaricamento;
        lista.setAttribute('aria-busy', 'true');
        if (!this.misure.length) {
            this.inCaricamento = true;
            this.mostraEsito('Caricamento del catalogo in corso…');
        }
        try {
            const dati = await this.leggi(lettura.signal, automatica);
            this.primaLettura = false;
            if (!lettura.attuale()) return true;
            this.misure = Array.isArray(dati) ? dati : [];
            pubblica(EVENTI.MISURE_AGGIORNATE, this.misure);
            this.ridisegna();
            if (!rilettura) this.mostraEsito(messaggioSuccesso);
            this.inCaricamento = false;
            return true;
        } catch (causa) {
            if (!lettura.attuale()) return true;
            if (!rilettura) {
                this.inCaricamento = false;
                this.mostraEsito(messaggioCatalogo(causa, messaggioRete('Riprova a caricare il catalogo.')), {
                    errore: true,
                    mostraLogin: causa?.stato === 401,
                    azioneRiprova: () => this.carica()
                });
            }
            if (rilancia) throw causa;
            return false;
        } finally {
            if (lettura.attuale()) lista.setAttribute('aria-busy', 'false');
        }
    }

    /** Le scelte delle misure negli altri pannelli seguono il catalogo, prima e dopo la rilettura. */
    async aggiornaDopoSalvataggio(messaggioSalvataggio) {
        pubblica(EVENTI.MISURE_AGGIORNATE, this.misure);
        if (!await this.carica({ messaggioSuccesso: messaggioSalvataggio })) {
            this.mostraEsito(
                `${messaggioSalvataggio} Aggiornamento completo dell’elenco non riuscito: usa Riprova per sincronizzare.`,
                { errore: true, azioneRiprova: () => this.carica() }
            );
            return;
        }
        pubblica(EVENTI.MISURE_AGGIORNATE, this.misure);
    }

    async crea() {
        const { formNuova, esitoNuova } = this;
        if (this.creazioneInCorso) return;
        this.creazioneInCorso = true;
        const submitBtn = formNuova.querySelector('button[type="submit"]');
        if (submitBtn) submitBtn.disabled = true;
        pulisciErroriForm(formNuova);
        if (esitoNuova) {
            esitoNuova.classList.remove('picus-errore');
            esitoNuova.textContent = 'Salvataggio misura in corso…';
        }
        const payload = {
            nome: formNuova.elements.titolo.value,
            descrizione: formNuova.elements.descrizione.value,
            erogabileADistanza: Boolean(formNuova.elements.remoto.checked)
        };
        try {
            const creata = await creaMisuraConCodice(payload);
            formNuova.reset();
            this.applicaAggiornamento(creata);
            const msg = `Misura ${creata.dati.codice} · ${creata.dati.nome} creata.`;
            if (esitoNuova) esitoNuova.textContent = msg;
            await this.aggiornaDopoSalvataggio(msg);
        } catch (causa) {
            if (esitoNuova) {
                esitoNuova.classList.add('picus-errore');
                esitoNuova.textContent = messaggioCatalogo(causa, 'Impossibile salvare la misura. Riprova.');
            }
            mostraErroriForm(formNuova, causa?.campi, MAPPA_CAMPI_NUOVA);
        } finally {
            this.creazioneInCorso = false;
            if (submitBtn) submitBtn.disabled = false;
        }
    }

    /** La prima lettura parte quando il server segue già la pagina; le altre quando cambia una misura. */
    collega() {
        this.formNuova.addEventListener('submit', event => {
            event.preventDefault();
            return this.crea();
        });
        let prima;
        const fatta = new Promise(risolvi => { prima = risolvi; });
        this.segui('catalogo', ({ automatica, rilancia } = {}) => this.carica({ automatica, rilancia }), {
            primaLettura: async ({ automatica, rilancia } = {}) => {
                try {
                    return await this.carica({ automatica, rilancia });
                } finally {
                    prima();
                }
            }
        });
        return fatta;
    }
}

/**
 * @param {{segui?: typeof iscrivi, conferma?: Function}} [dipendenze] iscrizione agli aggiornamenti e conferma della
 *     disattivazione, sostituibili nei test
 * @returns {Promise<void> | undefined} la prima lettura del catalogo, se la sezione c'è
 */
export function initCatalogoBanco(dipendenze = {}) {
    const lista = document.getElementById('catalogo-lista');
    const esitoLista = document.getElementById('catalogo-esito');
    const formNuova = document.getElementById('nuova-misura');
    if (!lista || !esitoLista || !formNuova) return undefined;
    return new CatalogoBanco({ lista, esitoLista, formNuova, ...dipendenze }).collega();
}
