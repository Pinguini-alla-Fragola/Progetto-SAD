/**
 * Passkey dell'account (#317), con lo stesso elenco per OPT, operatore e Banco: aggiunta con un nome obbligatorio,
 * nuovo nome e rimozione. La password resta sempre valida; senza supporto del browser la sezione lo dice e non offre
 * l'aggiunta. Aggiungere e rimuovere chiedono la password dell'account, cambiare nome no.
 */
import { iscrivi } from './aggiornamenti.js';
import { collegaOcchio } from './campo-password.js';
import { el, elSvg } from './dom.js';
import { mostraAttesa, mostraErroreSuControllo, mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { ilGiorno } from './formato-data.js';
import { LetturaRecente, annullata } from './lettura-recente.js';
import {
    elencoPasskey, messaggioPasskey, passkeySupportate, registraPasskey, rimuoviPasskey, rinominaPasskey
} from './passkey.js';

const NON_SUPPORTATE = 'Questo browser non consente di aggiungere passkey. Puoi accedere con la password.';
export const NOME_MANCANTE = 'Dai un nome alla passkey, così la riconosci dopo.';
const PASSWORD_MANCANTE = 'Scrivi la password dell’account.';
const CON_IL_DISPOSITIVO = 'Dopo la password la confermi con impronta, volto o PIN del dispositivo.';
const DOPO_LA_RIMOZIONE = 'Questa passkey non potrà più essere usata per accedere. Le altre sessioni del tuo account verranno chiuse.';

const GIORNO = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Europe/Rome' });
/** Data del calendario di Roma, per dire «oggi» e «ieri» anche a cavallo della mezzanotte. */
const CALENDARIO = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' });
const UN_GIORNO = 24 * 60 * 60 * 1000;

/** «Aggiunta il 2 dic 2026 · usata oggi», con «ieri», una data o «mai usata». */
export function descriviPasskey(passkey, ora = new Date()) {
    return `Aggiunta ${ilGiorno(GIORNO.format(new Date(passkey.creataIl)))} · ${uso(passkey.ultimoUsoIl, ora)}`;
}

function uso(istante, ora) {
    if (!istante) return 'mai usata';
    const usata = new Date(istante);
    const giorno = CALENDARIO.format(usata);
    if (giorno === CALENDARIO.format(ora)) return 'usata oggi';
    if (giorno === CALENDARIO.format(new Date(ora.getTime() - UN_GIORNO))) return 'usata ieri';
    return `usata ${ilGiorno(GIORNO.format(usata))}`;
}

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: `/img/icons.svg#${nome}` }));
    return svg;
}

/** Mostra o nasconde un campo della finestra: un campo nascosto è anche disattivato, così non conta nell'invio. */
function mostraCampo(campo, visibile) {
    campo.closest('label').hidden = !visibile;
    campo.disabled = !visibile;
}

/**
 * Apre la finestra per una sola operazione, con lo schema dei dialoghi di conferma: domanda, una riga sulle
 * conseguenze, «Indietro» e l'azione. Chiede il nome, la password o entrambi, li controlla prima di chiudere e svuota
 * i campi anche dopo Indietro o Esc.
 *
 * @returns {Promise<{etichetta: string, password: string} | null>} i valori, oppure null se annullata
 */
function chiedi(dialogo, { titolo, testo = '', azione, nome = null, password = false, pericolo = false }) {
    const form = dialogo.querySelector('form');
    const campoNome = form.elements.namedItem('etichetta');
    const campoPassword = form.elements.namedItem('password');
    const conferma = form.querySelector('button[type="submit"]');
    const conseguenze = dialogo.querySelector('[data-passkey-testo]');
    dialogo.querySelector('h2').textContent = titolo;
    conseguenze.textContent = testo;
    conseguenze.hidden = !testo;
    mostraCampo(campoNome, nome !== null);
    mostraCampo(campoPassword, password);
    campoNome.value = nome ?? '';
    conferma.textContent = azione;
    conferma.classList.toggle('btn-danger', pericolo);
    conferma.classList.toggle('btn-primary', !pericolo);
    pulisciErroriForm(form);
    dialogo.returnValue = '';

    const mancante = () => {
        if (nome !== null && !campoNome.value.trim()) return [campoNome, NOME_MANCANTE];
        if (password && !campoPassword.value) return [campoPassword, PASSWORD_MANCANTE];
        return null;
    };
    const controlla = evento => {
        pulisciErroriForm(form);
        const [campo, messaggio] = mancante() ?? [];
        if (!campo) return;
        evento.preventDefault();
        mostraErroreSuControllo(campo, messaggio);
        campo.focus();
    };
    form.addEventListener('submit', controlla);
    return new Promise(risolvi => {
        dialogo.addEventListener('close', () => {
            form.removeEventListener('submit', controlla);
            const valori = dialogo.returnValue === 'conferma'
                ? { etichetta: campoNome.value.trim(), password: campoPassword.value } : null;
            form.reset();
            pulisciErroriForm(form);
            risolvi(valori);
        }, { once: true });
        dialogo.showModal();
        (nome !== null ? campoNome : campoPassword).focus();
    });
}

/**
 * Una passkey aggiunta, rinominata o tolta da un altro dispositivo compare da sola: l'elenco si rilegge senza messaggi,
 * ma non durante un'operazione o con la finestra aperta, e al Banco solo con le impostazioni aperte.
 *
 * @param {Element} sezione
 * @param {{segui?: typeof iscrivi}} [dipendenze] per i test
 */
export function collegaPasskeyAccount(sezione, { segui = iscrivi } = {}) {
    const parte = nome => sezione.querySelector(`[data-passkey-${nome}]`);
    const elenco = parte('elenco');
    const vuoto = parte('vuoto');
    const form = parte('form');
    const esito = parte('esito');
    const dialogo = parte('conferma');
    dialogo.querySelector('[data-annulla]').addEventListener('click', () => dialogo.close());
    const occhio = dialogo.querySelector('[data-occhio]');
    if (occhio) collegaOcchio(occhio);
    const aggiungi = form.querySelector('button[type="submit"]');
    // Nelle impostazioni del Banco il nome si scrive sopra l'elenco; nei profili lo chiede la finestra.
    const campoNome = form.elements.namedItem('etichetta');
    let occupato = true;
    /** Pulsante «Rinomina» di ogni passkey nell'elenco attuale, per tornarci dopo il nuovo nome. */
    let pulsantiRinomina = new Map();
    /** Pulsante «Elimina» di ogni passkey, per tenerci il fuoco quando l'elenco si rilegge da solo. */
    let pulsantiElimina = new Map();
    let letto = false;
    /** Un segnale arrivato durante un'operazione o con la finestra aperta: l'elenco si rilegge appena tornano libere. */
    let inAttesa = false;
    /** Solo l'ultima lettura partita cambia l'elenco: una risposta superata, anche a comando finito, si scarta. */
    const letture = new LetturaRecente();

    async function rinomina(passkey, pulsante) {
        if (occupato) return;
        const valori = await chiedi(dialogo, { titolo: 'Rinomina la passkey', azione: 'Salva', nome: passkey.etichetta });
        if (!valori || valori.etichetta === passkey.etichetta) { pulsante.focus(); await recupera(); return; }
        if (await esegui('Salvataggio del nome', () => rinominaPasskey(passkey.id, valori.etichetta), 'Nome salvato.')) {
            (pulsantiRinomina.get(passkey.id) ?? aggiungi).focus();
        }
    }

    async function elimina(passkey, pulsante) {
        if (occupato) return;
        const valori = await chiedi(dialogo, {
            titolo: `Eliminare la passkey «${passkey.etichetta}»?`, testo: DOPO_LA_RIMOZIONE, azione: 'Elimina',
            password: true, pericolo: true
        });
        if (!valori) { pulsante.focus(); await recupera(); return; }
        if (await esegui('Eliminazione della passkey', () => rimuoviPasskey(passkey.id, valori.password), 'Passkey eliminata.')) {
            aggiungi.focus();
        }
    }

    function pulsante(testo, classe, etichetta, azione) {
        const nodo = el('button', testo, classe);
        nodo.type = 'button';
        nodo.setAttribute('aria-label', etichetta);
        nodo.addEventListener('click', () => azione(nodo));
        return nodo;
    }

    function riga(passkey) {
        const voce = el('li', null, 'passkey-riga');
        const segno = el('span', null, 'passkey-segno');
        segno.append(icona('shield'));
        const testo = el('div', null, 'passkey-testo');
        testo.append(el('strong', passkey.etichetta), el('span', descriviPasskey(passkey), 'picus-meta'));
        const azioni = el('div', null, 'passkey-azioni');
        const nuovoNome = pulsante('Rinomina', 'btn btn-ghost btn-sm', `Rinomina la passkey ${passkey.etichetta}`,
            nodo => rinomina(passkey, nodo));
        const togli = pulsante('Elimina', 'btn btn-ghost btn-ghost-danger btn-sm', `Elimina la passkey ${passkey.etichetta}`,
            nodo => elimina(passkey, nodo));
        pulsantiRinomina.set(passkey.id, nuovoNome);
        pulsantiElimina.set(passkey.id, togli);
        azioni.append(nuovoNome, togli);
        voce.append(segno, testo, azioni);
        return voce;
    }

    /**
     * Rilegge l'elenco. Un'operazione riuscita si vede nell'elenco stesso e non ha messaggio: il testo di
     * {@code riuscita} compare solo se l'elenco non si rilegge, per dire che l'operazione è comunque avvenuta.
     */
    async function carica(riuscita = '', { automatica = false } = {}) {
        elenco.setAttribute('aria-busy', 'true');
        const lettura = letture.avvia();
        try {
            const voci = await elencoPasskey({ automatica, signal: lettura.signal });
            if (!lettura.attuale()) return;
            // Un'operazione cominciata mentre arrivava la rilettura automatica rilegge l'elenco da sé alla fine; con la
            // finestra chiusa senza operazione la rilettura si recupera.
            if (automatica && (occupato || dialogo.open)) { inAttesa = true; return; }
            inAttesa = false;
            const fuoco = pulsanteConIlFuoco();
            pulsantiRinomina = new Map();
            pulsantiElimina = new Map();
            elenco.replaceChildren(...voci.map(riga));
            vuoto.hidden = voci.length > 0;
            letto = true;
            // Il fuoco su un pulsante dell'elenco riletto torna sullo stesso pulsante della stessa passkey.
            if (fuoco) ((fuoco.elimina ? pulsantiElimina : pulsantiRinomina).get(fuoco.id) ?? aggiungi).focus();
        } catch (causa) {
            if (automatica || annullata(causa) || !lettura.attuale()) return;
            mostraEsito(esito, `${riuscita} Elenco non aggiornato. ${causa.message}`.trim(),
                { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            if (lettura.attuale()) elenco.setAttribute('aria-busy', 'false');
            letture.conclusa(lettura);
        }
    }

    /** Il pulsante dell'elenco che ha il fuoco, come passkey e azione, per ritrovarlo nell'elenco riletto. */
    function pulsanteConIlFuoco() {
        const attivo = (sezione.ownerDocument ?? globalThis.document)?.activeElement;
        for (const [id, nodo] of pulsantiRinomina) if (nodo === attivo) return { id, elimina: false };
        for (const [id, nodo] of pulsantiElimina) if (nodo === attivo) return { id, elimina: true };
        return null;
    }

    /**
     * Recupera la rilettura rimasta in attesa, appena l'operazione o la finestra lasciano libero l'elenco.
     *
     * @returns {Promise<void>} la rilettura, che non fallisce mai: una lettura automatica non riuscita resta silenziosa
     */
    function recupera() {
        return inAttesa && !occupato && !dialogo.open ? carica('', { automatica: true }) : Promise.resolve();
    }

    /**
     * Un'operazione alla volta: l'attesa e gli errori restano accanto alla sezione, l'elenco si rilegge dal server.
     *
     * @returns {Promise<boolean>} se l'operazione è riuscita; il fuoco lo sposta chi la chiede, a pulsanti riattivati
     */
    async function esegui(attesa, operazione, riuscita) {
        occupato = true;
        // Una lettura partita prima dell'operazione la precede: si annulla e il segnale resta in attesa.
        if (letture.inCorso) inAttesa = true;
        letture.annulla();
        aggiungi.disabled = true;
        mostraAttesa(esito, attesa);
        let fatta = false;
        try {
            await operazione();
            mostraEsito(esito, '');
            await carica(riuscita);
            fatta = true;
        } catch (causa) {
            // Annullare la finestra del browser non è un errore, ma nemmeno una conferma: testo semplice.
            const annullata = causa?.name === 'NotAllowedError';
            mostraEsito(esito, messaggioPasskey(causa),
                { errore: !annullata, neutro: annullata, mostraLogin: causa?.stato === 401 });
        } finally {
            occupato = false;
            aggiungi.disabled = !passkeySupportate('create');
        }
        // Dopo un'operazione riuscita l'elenco è già riletto; dopo un errore si recupera un segnale arrivato nel mentre.
        await recupera();
        return fatta;
    }

    form.addEventListener('submit', async evento => {
        evento.preventDefault();
        if (occupato) return;
        pulisciErroriForm(form);
        let nome = campoNome?.value.trim() ?? null;
        if (campoNome && !nome) {
            mostraErroreSuControllo(campoNome, NOME_MANCANTE);
            campoNome.focus();
            return;
        }
        const valori = await chiedi(dialogo, campoNome
            ? { titolo: `Aggiungere la passkey «${nome}»?`, testo: CON_IL_DISPOSITIVO, azione: 'Continua', password: true }
            : { titolo: 'Aggiungere una passkey?', testo: CON_IL_DISPOSITIVO, azione: 'Continua', nome: '', password: true });
        if (!valori) { aggiungi.focus(); await recupera(); return; }
        nome = campoNome ? nome : valori.etichetta;
        if (await esegui('Conferma con il dispositivo', () => registraPasskey(nome, valori.password), 'Passkey aggiunta.')) {
            form.reset();
            aggiungi.focus();
        }
    });

    segui('utenze', ({ automatica } = {}) => {
        const visibile = !sezione.closest('[hidden]');
        if (!letto || !visibile) return undefined;
        if (occupato || dialogo.open) { inAttesa = true; return undefined; }
        return carica('', { automatica });
    });
    aggiungi.disabled = true;
    if (!passkeySupportate('create')) mostraEsito(esito, NON_SUPPORTATE, { errore: true });
    return leggiQuandoSbloccate(sezione, carica).finally(() => {
        occupato = false;
        aggiungi.disabled = !passkeySupportate('create');
    });
}

/**
 * Il Banco tiene le passkey tra le impostazioni protette e il server le elenca solo a impostazioni sbloccate: lì
 * l'elenco si legge a ogni sblocco, cioè a ogni apertura delle impostazioni. Altrove, e senza protezione configurata,
 * si legge subito.
 *
 * @returns {Promise<void>} la prima lettura
 */
function leggiQuandoSbloccate(sezione, leggi) {
    const documento = sezione.ownerDocument;
    const protetta = sezione.closest('[data-impostazioni-contenuto]')
        && documento.querySelector('[data-sblocco-impostazioni]');
    if (!protetta) return leggi();
    return new Promise(risolvi => ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => risolvi(leggi()), { documento }));
}

/**
 * Collega le sezioni delle passkey della pagina; lo chiama l'avvio della dashboard, importare il modulo non ha effetti.
 * Non aspetta le prime letture: al Banco l'elenco si legge solo allo sblocco delle impostazioni.
 */
export function collegaPasskeyDellaPagina(documento = globalThis.document) {
    for (const sezione of documento.querySelectorAll('[data-passkey-account]')) void collegaPasskeyAccount(sezione);
}
