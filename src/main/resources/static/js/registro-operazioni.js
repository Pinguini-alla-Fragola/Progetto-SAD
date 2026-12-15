import { iscrivi } from './aggiornamenti.js';
import { api, CODICE_IMPOSTAZIONI_BLOCCATE } from './area-client.js';
import { el } from './dom.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { formattaDataOra } from './formato-data.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';
import { messaggioErrore } from './esiti-form.js';

const VOCI = '/api/registro/operazioni';
const CATALOGO = '/api/registro/catalogo';
/** Valore del filtro sull'esito che raccoglie Negata, Dati non validi, In conflitto ed Errore. */
const NON_RIUSCITE = 'NON_RIUSCITE';
const COLONNE = ['Data e ora', 'Account', 'Operazione', 'Esito', 'Indirizzo IP'];
const byId = id => document.getElementById(id);

/**
 * Parametri della richiesta di una pagina del registro. Il filtro sull'operazione vale `gruppo:CODICE` per un gruppo
 * intero o `operazione:CODICE` per una sola operazione.
 */
export function parametriRegistro({ dal, al, operazione, esito, ruolo, account }, pagina) {
    const parametri = new URLSearchParams({ pagina: String(pagina) });
    const [tipo, codice] = (operazione ?? '').split(':');
    const valori = { dal, al, esito, ruolo, account, [tipo === 'gruppo' ? 'gruppo' : 'operazione']: codice };
    for (const [nome, valore] of Object.entries(valori)) {
        if (valore) parametri.set(nome, valore);
    }
    return parametri;
}

/** Una voce come la mostra la tabella: solo nomi, mai codici tecnici. */
export function descriviVoce(voce) {
    const account = voce.account
        ? { nome: voce.account.nome ?? 'Account non trovato', id: voce.account.id }
        : { nome: 'Nessun account', id: null };
    return {
        quando: formattaDataOra(voce.istante),
        account,
        ruolo: voce.etichettaRuolo ?? '',
        operazione: voce.etichettaOperazione || 'Operazione non più prevista',
        esito: voce.etichettaEsito,
        codiceEsito: voce.esito,
        indirizzo: voce.indirizzoIp || null
    };
}

/** «1–20 di 135 operazioni», oppure il solo totale quando sta tutto in una pagina. */
export function riepilogoPagina({ pagina, dimensione, totale }, mostrate) {
    if (!totale) return '';
    const conteggio = `${totale} ${totale === 1 ? 'operazione' : 'operazioni'}`;
    if (totale <= dimensione) return conteggio;
    const primo = pagina * dimensione + 1;
    return `${primo}–${primo + mostrate - 1} di ${conteggio}`;
}

/** Primo giorno che il registro può ancora contenere e giorno di oggi, ora di Roma, per i campi del periodo. */
export function limitiPeriodo(mesi, adesso = new Date()) {
    const oggi = daIsoAOraDiRoma(adesso.toISOString()).slice(0, 10);
    const [anno, mese, giorno] = oggi.split('-').map(Number);
    const ultimoDelMese = new Date(Date.UTC(anno, mese - 1 - mesi + 1, 0)).getUTCDate();
    const inizio = new Date(Date.UTC(anno, mese - 1 - mesi, Math.min(giorno, ultimoDelMese)));
    return { minimo: inizio.toISOString().slice(0, 10), massimo: oggi };
}

function opzione(testo, valore) {
    const nodo = el('option', testo);
    nodo.value = valore;
    return nodo;
}

/** Scelte dei filtri lette dal catalogo: operazioni per gruppo, esiti e ruoli. */
function compilaFiltri(form, catalogo) {
    const operazioni = form.elements.namedItem('operazione');
    const gruppi = catalogo.gruppi.map(({ codice, etichetta, operazioni: voci }) => {
        const gruppo = el('optgroup');
        gruppo.label = etichetta;
        gruppo.append(opzione(`${etichetta}: tutte`, `gruppo:${codice}`),
            ...voci.map(voce => opzione(voce.etichetta, `operazione:${voce.codice}`)));
        return gruppo;
    });
    operazioni.replaceChildren(opzione('Tutte', ''), ...gruppi);
    form.elements.namedItem('esito').replaceChildren(opzione('Tutti', ''), opzione('Non riuscite', NON_RIUSCITE),
        ...catalogo.esiti.map(esito => opzione(esito.etichetta, esito.codice)));
    form.elements.namedItem('ruolo').replaceChildren(opzione('Tutti', ''),
        ...catalogo.ruoli.map(ruolo => opzione(ruolo.etichetta, ruolo.codice)));
    limitaPeriodo(form, limitiPeriodo(catalogo.conservazioneMesi));
}

/** I campi del periodo ammettono solo i giorni conservati, con la fine non prima dell'inizio. */
function limitaPeriodo(form, { minimo, massimo }) {
    const dal = form.elements.namedItem('dal');
    const al = form.elements.namedItem('al');
    Object.assign(dal, { min: minimo, max: al.value || massimo });
    Object.assign(al, { min: dal.value || minimo, max: massimo });
}

function cella(etichetta, ...contenuto) {
    const nodo = el('td');
    nodo.setAttribute('role', 'cell');
    nodo.dataset.colonna = etichetta;
    nodo.append(...contenuto);
    return nodo;
}

function cellaAccount({ account, ruolo }, filtraAccount) {
    const nome = account.id
        ? el('button', account.nome, 'registro-account')
        : el('span', account.nome, 'registro-senza-account');
    if (account.id) {
        nome.type = 'button';
        nome.append(el('span', ': mostra solo le sue operazioni', 'sr-only'));
        nome.addEventListener('click', () => filtraAccount(account));
    }
    return cella(COLONNE[1], nome, el('span', ruolo, 'registro-ruolo'));
}

function riga(voce, filtraAccount) {
    const descritta = descriviVoce(voce);
    const quando = el('time', descritta.quando);
    quando.dateTime = voce.istante;
    const esito = el('span', descritta.esito, 'registro-esito');
    esito.dataset.esito = descritta.codiceEsito;
    const indirizzo = descritta.indirizzo
        ? el('span', descritta.indirizzo, 'registro-indirizzo')
        : el('span', 'Non disponibile', 'registro-indirizzo registro-assente');
    const nodo = el('tr');
    nodo.setAttribute('role', 'row');
    nodo.append(cella(COLONNE[0], quando), cellaAccount(descritta, filtraAccount),
        cella(COLONNE[2], el('span', descritta.operazione, 'registro-operazione')), cella(COLONNE[3], esito),
        cella(COLONNE[4], indirizzo));
    return nodo;
}

/** Problema nel caricamento: il messaggio, «Riprova» e, a sessione chiusa, il ritorno al login. */
function descriviProblema(errore) {
    const campi = Object.values(errore?.campi ?? {});
    if (errore?.stato === 400 && campi.length) return 'Controlla i filtri: ' + campi.join('; ') + '.';
    return messaggioErrore(errore, { rete: 'Riprova a caricare il registro.' });
}

/**
 * Collega la scheda «Registro delle operazioni» delle Impostazioni Banco: si carica ogni volta che diventa visibile,
 * così mostra anche le operazioni appena fatte. In vista e sulla prima pagina, quella delle voci più recenti, si
 * rilegge da sola a ogni voce nuova (#441); le altre pagine non si spostano sotto chi le sta leggendo.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initRegistroOperazioni({ segui = iscrivi } = {}) {
    const impostazioni = byId('impostazioni');
    const pannello = byId('impostazioni-registro');
    if (!impostazioni || !pannello) return;
    const form = byId('registro-filtri');
    const nodi = {
        voci: byId('registro-voci'), tabella: byId('registro-tabella'), contenitore: byId('registro-contenitore'),
        riepilogo: byId('registro-riepilogo'), vuoto: byId('registro-vuoto'), problema: byId('registro-problema'),
        pagine: byId('registro-pagine'), pagina: byId('registro-pagina'), precedente: byId('registro-precedente'),
        successiva: byId('registro-successiva'), cancella: byId('registro-cancella'),
        filtroAccount: byId('registro-account-filtro'), nomeAccount: byId('registro-account-nome'),
        conservazione: byId('registro-conservazione')
    };
    const contenuto = pannello.closest?.('[data-impostazioni-contenuto]');
    let catalogo = null;
    let account = null;
    let pagina = 0;
    let ultima = 0;
    let visibile = false;

    const filtri = () => ({
        dal: form.elements.namedItem('dal').value, al: form.elements.namedItem('al').value,
        operazione: form.elements.namedItem('operazione').value, esito: form.elements.namedItem('esito').value,
        ruolo: form.elements.namedItem('ruolo').value, account: account?.id ?? ''
    });
    const filtrato = () => Object.values(filtri()).some(Boolean);

    const segnaFiltri = () => {
        for (const campo of form.querySelectorAll('.campo')) {
            campo.dataset.attivo = String(Boolean(campo.querySelector('input, select')?.value));
        }
        nodi.filtroAccount.hidden = !account;
        nodi.nomeAccount.textContent = account?.nome ?? '';
        nodi.cancella.hidden = !filtrato();
        if (catalogo) limitaPeriodo(form, limitiPeriodo(catalogo.conservazioneMesi));
    };

    const leggiCatalogo = async () => {
        if (catalogo) return;
        const letto = await api(CATALOGO, { sblocco: true });
        compilaFiltri(form, letto);
        nodi.conservazione.textContent = `${letto.conservazioneMesi} ${letto.conservazioneMesi === 1 ? 'mese' : 'mesi'}`;
        catalogo = letto;
    };

    const mostraPagina = (letta, fuoco) => {
        const pagineTotali = Math.max(1, Math.ceil(letta.totale / letta.dimensione));
        // La pagina chiesta non esiste più, per esempio dopo la pulizia delle voci scadute: si torna all'ultima.
        if (!letta.elementi.length && letta.pagina >= pagineTotali && letta.totale > 0) {
            void carica(pagineTotali - 1, fuoco);
            return;
        }
        const righe = letta.elementi.map(voce => riga(voce, filtraAccount));
        nodi.voci.replaceChildren(...righe);
        nodi.tabella.hidden = !righe.length;
        nodi.problema.hidden = true;
        nodi.riepilogo.textContent = riepilogoPagina(letta, righe.length);
        nodi.vuoto.textContent = filtrato() ? 'Nessuna operazione con questi filtri.' : 'Nessuna operazione registrata.';
        nodi.vuoto.hidden = righe.length > 0;
        nodi.pagine.hidden = pagineTotali === 1;
        nodi.pagina.textContent = `Pagina ${letta.pagina + 1} di ${pagineTotali}`;
        nodi.precedente.disabled = letta.pagina === 0;
        nodi.successiva.disabled = letta.pagina + 1 >= pagineTotali;
        pagina = letta.pagina;
        if (fuoco) nodi.riepilogo.focus();
    };

    const mostraProblema = errore => {
        const messaggio = el('p', descriviProblema(errore), 'picus-esito picus-errore');
        messaggio.setAttribute('role', 'alert');
        nodi.problema.replaceChildren(messaggio);
        // Con filtri non validi ripetere la stessa richiesta non serve: si correggono i filtri.
        if (errore?.stato !== 400) {
            const riprova = el('button', 'Riprova', 'btn btn-secondary btn-sm');
            riprova.type = 'button';
            riprova.addEventListener('click', () => carica());
            nodi.problema.append(riprova);
        }
        if (errore?.stato === 401) {
            const accedi = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
            accedi.href = '/login';
            nodi.problema.append(accedi);
        }
        nodi.problema.hidden = false;
        nodi.tabella.hidden = true;
        nodi.vuoto.hidden = true;
        nodi.pagine.hidden = true;
        nodi.riepilogo.textContent = '';
    };

    /**
     * Legge una pagina; una risposta arrivata dopo una richiesta più recente si scarta. Una rilettura automatica non
     * riuscita lascia in vista le voci di prima.
     */
    async function carica(nuovaPagina = pagina, fuoco = false, { automatica = false } = {}) {
        const numero = ++ultima;
        segnaFiltri();
        nodi.contenitore.setAttribute('aria-busy', 'true');
        if (nodi.tabella.hidden && !automatica) nodi.riepilogo.textContent = 'Caricamento del registro…';
        try {
            await leggiCatalogo();
            const letta = await api(VOCI + '?' + parametriRegistro(filtri(), Math.max(0, nuovaPagina)),
                { sblocco: true, automatica });
            if (numero === ultima) mostraPagina(letta, fuoco);
        } catch (errore) {
            // Con le impostazioni richiuse la scheda si rilegge da sola dopo lo sblocco.
            if (errore?.codice === CODICE_IMPOSTAZIONI_BLOCCATE) visibile = false;
            if (numero === ultima && !automatica) mostraProblema(errore);
        } finally {
            if (numero === ultima) nodi.contenitore.setAttribute('aria-busy', 'false');
        }
    }

    function filtraAccount(scelto) {
        account = scelto;
        return carica(0, true);
    }

    form.addEventListener('change', () => carica(0));
    form.addEventListener('submit', evento => {
        evento.preventDefault();
        return carica(0);
    });
    byId('registro-account-togli').addEventListener('click', () => filtraAccount(null));
    nodi.cancella.addEventListener('click', () => {
        form.reset();
        account = null;
        return carica(0);
    });
    nodi.precedente.addEventListener('click', () => carica(pagina - 1, true));
    nodi.successiva.addEventListener('click', () => carica(pagina + 1, true));

    const visibileOra = () => !impostazioni.hidden && !contenuto?.hidden && !pannello.hidden;
    const caricaSeAppenaVisibile = () => {
        const ora = visibileOra();
        const appena = ora && !visibile;
        visibile = ora;
        return appena ? carica() : undefined;
    };
    // La chiusura delle impostazioni nasconde la scheda senza avvisarla: a ogni sblocco, se è in vista, si rilegge
    // con gli stessi filtri, perché chiusura e sblocco hanno appena aggiunto voci.
    const rileggiDopoLoSblocco = () => {
        visibile = visibileOra();
        return visibile ? carica() : undefined;
    };
    for (const evento of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) {
        ascolta(evento, caricaSeAppenaVisibile);
    }
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, rileggiDopoLoSblocco);
    // «Operazioni» in Logs › Assistenti collegati: solo le operazioni dell'account, senza gli altri filtri. Se la
    // scheda è già in vista si rilegge subito; altrimenti la lettura parte quando la scheda si apre.
    ascolta(EVENTI.REGISTRO_ACCOUNT, scelto => {
        if (!scelto?.id) return undefined;
        form.reset();
        account = { id: scelto.id, nome: scelto.nome ?? 'Account' };
        segnaFiltri();
        return visibileOra() && visibile ? carica(0, true) : undefined;
    });
    segui('registro', ({ automatica } = {}) => {
        visibile = visibile && visibileOra();
        return visibile && pagina === 0 ? carica(0, false, { automatica }) : undefined;
    });
    return caricaSeAppenaVisibile();
}
