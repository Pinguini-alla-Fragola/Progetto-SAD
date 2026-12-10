/**
 * Pagina riservata al team per gestire incidenti e manutenzioni (#435). I dati si leggono dal file pubblico indicato da
 * data-sorgente; le operazioni passano dalle API di gestione con la chiave del team, che resta solo nella scheda del
 * browser. Regole, permessi e stati li decide il server: qui si compilano i moduli e si mostrano gli esiti.
 */
const CHIAVE_SESSIONE = 'picus-stato-chiave';
const FUSO = 'Europe/Rome';
const IMPATTO = {
    MINORE: ['Impatto minore', 'attenzione'],
    RILEVANTE: ['Impatto rilevante', 'attenzione'],
    CRITICO: ['Impatto critico', 'guasto']
};
const MANUTENZIONE = {
    PROGRAMMATA: ['Programmata', 'programmata'],
    IN_CORSO: ['In corso', 'manutenzione'],
    CONCLUSA: ['Conclusa', 'ok']
};
const MESSAGGI = {
    chiaveRifiutata: 'Chiave non valida o gestione disattivata. Inseriscila di nuovo.',
    reteAssente: 'Il servizio non risponde. Riprova tra qualche minuto.',
    datiAssenti: 'Impossibile leggere gli eventi pubblicati. Riprova tra qualche minuto.',
    nessunServizio: 'Seleziona almeno un servizio.',
    dateNonValide: 'Indica inizio e fine con data e ora. Alle 02:30 del giorno del passaggio all’ora legale l’ora non esiste.'
};

const el = (tag, testo, classe) => {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = String(testo);
    if (classe) nodo.className = classe;
    return nodo;
};
const trova = selettore => document.querySelector(selettore);

/** Minuti di scarto del fuso italiano rispetto a UTC in un istante, per esempio 60 d'inverno e 120 d'estate. */
function scartoItalia(istante) {
    const nome = new Intl.DateTimeFormat('en-US', { timeZone: FUSO, timeZoneName: 'longOffset' })
        .formatToParts(new Date(istante)).find(parte => parte.type === 'timeZoneName')?.value ?? 'GMT';
    const trovato = /GMT([+-])(\d{2}):(\d{2})/.exec(nome);
    return trovato ? (trovato[1] === '-' ? -1 : 1) * (Number(trovato[2]) * 60 + Number(trovato[3])) : 0;
}

/** Da «2026-12-07T21:00», ora italiana, a «2026-12-07T21:00:00+01:00». Vuoto, malformato o inesistente dà null. */
export function istanteItaliano(locale) {
    const trovato = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(locale ?? '');
    if (!trovato) return null;
    const [anno, mese, giorno, ora, minuti] = trovato.slice(1).map(Number);
    const nominale = Date.UTC(anno, mese - 1, giorno, ora, minuti);
    const scarto = scartoItalia(nominale - scartoItalia(nominale) * 60_000);
    const segno = scarto < 0 ? '-' : '+';
    const assoluto = Math.abs(scarto);
    const due = numero => String(numero).padStart(2, '0');
    const istante = `${locale}:00${segno}${due(Math.floor(assoluto / 60))}:${due(assoluto % 60)}`;
    // Un'ora saltata dal passaggio all'ora legale tornerebbe indietro o avanti di un'ora: la si rifiuta.
    return localeItaliano(istante) === locale ? istante : null;
}

/** Da un istante ISO a «2026-12-07T21:00», ora italiana, per riempire un campo data e ora. */
export function localeItaliano(istante) {
    const testo = new Intl.DateTimeFormat('sv-SE', {
        timeZone: FUSO, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit'
    }).format(new Date(istante));
    return testo.replace(' ', 'T');
}

const quando = valore => {
    const nodo = el('time', new Intl.DateTimeFormat('it-IT', {
        day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: FUSO
    }).format(new Date(valore)));
    nodo.dateTime = valore;
    return nodo;
};

const SVG = 'http://www.w3.org/2000/svg';
function etichetta([testo, tono]) {
    const nodo = el('span', null, 'etichetta');
    nodo.dataset.tono = tono;
    const svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('class', 'segno');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    const uso = document.createElementNS(SVG, 'use');
    uso.setAttribute('href', `#segno-${tono}`);
    svg.append(uso);
    nodo.append(svg, el('span', testo));
    return nodo;
}

function fatti(coppie) {
    const lista = el('dl', null, 'fatti');
    for (const [termine, valore] of coppie) {
        if (valore == null || valore === '') continue;
        const descrizione = el('dd');
        descrizione.append(valore);
        const coppia = el('div');
        coppia.append(el('dt', termine), descrizione);
        lista.append(coppia);
    }
    return lista;
}

function cronologia(aggiornamenti) {
    const elenco = el('ol', null, 'cronologia');
    const ordinati = [...(aggiornamenti ?? [])].sort((a, b) => Date.parse(b.pubblicatoIl) - Date.parse(a.pubblicatoIl));
    elenco.append(...ordinati.map(aggiornamento => {
        const voce = el('li');
        voce.append(quando(aggiornamento.pubblicatoIl), el('p', aggiornamento.testo));
        return voce;
    }));
    return elenco;
}

const pagina = {
    sorgente: document.body.dataset.sorgente,
    esito: trova('[data-esito]'),
    gestione: trova('[data-gestione]'),
    chiaveModulo: trova('[data-chiave-modulo]'),
    chiaveCampo: trova('[data-chiave]'),
    chiaveAttiva: trova('[data-chiave-attiva]'),
    incidenti: trova('[data-incidenti]'),
    manutenzioni: trova('[data-manutenzioni]'),
    nuovoIncidente: trova('[data-nuovo-incidente]'),
    manutenzioneModulo: trova('[data-manutenzione-modulo]')
};
const stato = {
    chiave: sessionStorage.getItem(CHIAVE_SESSIONE),
    dati: null,
    /** Incidenti del team ancora aperti, letti dalle API di gestione. Assenti senza chiave. */
    incidenti: null,
    erroreIncidenti: null,
    modifica: null,
    /** Orari della manutenzione in modifica, come arrivati dall'API e come mostrati nei campi. */
    originali: null
};

function mostraEsito(testo, tono = 'attenzione') {
    pagina.esito.textContent = testo ?? '';
    pagina.esito.dataset.tono = tono;
    pagina.esito.hidden = !testo;
    if (testo) pagina.esito.scrollIntoView({ block: 'nearest' });
}

/** Chiamata di gestione con la chiave del team. Restituisce il corpo JSON o lancia un errore con il testo da mostrare. */
async function chiama(percorso, metodo, corpo) {
    let risposta;
    try {
        risposta = await fetch(percorso, {
            method: metodo,
            headers: { Authorization: `Bearer ${stato.chiave}`, 'Content-Type': 'application/json' },
            body: corpo === undefined ? undefined : JSON.stringify(corpo)
        });
    } catch {
        throw new Error(MESSAGGI.reteAssente);
    }
    if (risposta.status === 401) {
        impostaChiave(null);
        throw new Error(MESSAGGI.chiaveRifiutata);
    }
    const dati = await risposta.json().catch(() => ({}));
    if (!risposta.ok) {
        const errore = new Error(dati.errore ?? `Operazione non riuscita (${risposta.status}).`);
        errore.stato = risposta.status;
        throw errore;
    }
    return dati;
}

/**
 * Gli incidenti su cui il team può agire vengono dalle API di gestione e non da `stato.json`: la pagina pubblica
 * comprende anche i disservizi rilevati dalle sonde, che non si possono aggiornare né risolvere.
 */
async function leggiIncidenti() {
    stato.incidenti = null;
    stato.erroreIncidenti = null;
    if (!stato.chiave) return;
    try {
        stato.incidenti = await chiama('incidenti', 'GET');
    } catch (errore) {
        // Una chiave rifiutata nasconde il pannello degli incidenti: il motivo va dove l'operatore lo vede.
        if (stato.chiave) stato.erroreIncidenti = errore.message;
        else mostraEsito(errore.message);
    }
}

/** Legge `stato.json` e ridisegna la pagina. Un errore di lettura è già mostrato all'utente, non si propaga. */
async function leggiDati() {
    try {
        const risposta = await fetch(pagina.sorgente, { cache: 'no-store' });
        if (!risposta.ok) throw new Error();
        stato.dati = await risposta.json();
    } catch {
        mostraEsito(MESSAGGI.datiAssenti);
        return;
    }
    await leggiIncidenti();
    mostra();
}

function impostaChiave(chiave) {
    stato.chiave = chiave || null;
    if (stato.chiave) sessionStorage.setItem(CHIAVE_SESSIONE, stato.chiave);
    else sessionStorage.removeItem(CHIAVE_SESSIONE);
    pagina.gestione.hidden = !stato.chiave;
    pagina.chiaveModulo.hidden = Boolean(stato.chiave);
    pagina.chiaveAttiva.hidden = !stato.chiave;
    pagina.chiaveCampo.value = '';
}

function componentiScelti(modulo) {
    return [...modulo.querySelectorAll('[data-componenti] input:checked')].map(campo => campo.value);
}

function riempiComponenti() {
    const componenti = stato.dati?.componenti ?? [];
    for (const contenitore of document.querySelectorAll('[data-componenti]')) {
        const scelti = new Set([...contenitore.querySelectorAll('input:checked')].map(campo => campo.value));
        contenitore.replaceChildren(...componenti.map(componente => {
            const campo = el('input');
            campo.type = 'checkbox';
            campo.value = componente.id;
            campo.checked = scelti.has(componente.id);
            const voce = el('label');
            voce.append(campo, el('span', componente.nome));
            return voce;
        }));
    }
}

function nomiServizi(ids) {
    const nomi = new Map((stato.dati?.componenti ?? []).map(componente => [componente.id, componente.nome]));
    return (ids ?? []).map(id => nomi.get(id) ?? id).join(', ');
}

/**
 * Esegue un'operazione, mostra l'esito e ricarica gli eventi. I comandi restano disabilitati finché non finisce.
 * Gli errori sono gestiti qui dentro: chi la chiama da un gestore di evento può ignorare la Promise con `void`.
 */
async function esegui(comandi, operazione, riuscita) {
    comandi.forEach(comando => { comando.disabled = true; });
    mostraEsito('');
    try {
        await operazione();
        mostraEsito(riuscita, 'ok');
        await leggiDati();
    } catch (errore) {
        mostraEsito(errore.message);
    } finally {
        comandi.forEach(comando => { comando.disabled = false; });
    }
}

/** Campo di testo con il suo comando, per aggiornamenti e messaggi finali. */
function azione(titolo, obbligatorio, testoComando, secondario, esegue) {
    const modulo = el('form', null, 'azione');
    const campo = el('textarea');
    campo.rows = 2;
    campo.maxLength = 1000;
    campo.required = obbligatorio;
    const nome = el('label', titolo);
    nome.append(campo);
    const comando = el('button', testoComando);
    comando.type = 'submit';
    if (secondario) comando.className = 'secondario';
    const comandi = el('div', null, 'comandi');
    comandi.append(comando);
    modulo.append(nome, comandi);
    modulo.addEventListener('submit', evento => {
        evento.preventDefault();
        const testo = campo.value.trim();
        void esegui([comando], () => esegue(testo), 'Fatto: la pagina pubblica è aggiornata.');
    });
    return modulo;
}

function schedaIncidente(incidente) {
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    testata.append(el('h3', incidente.titolo), etichetta(IMPATTO[incidente.impatto] ?? ['In corso', 'guasto']));
    const base = `incidenti/${encodeURIComponent(incidente.id)}`;
    scheda.append(testata,
        fatti([['Servizi', nomiServizi(incidente.componenti)], ['Inizio', quando(incidente.iniziatoIl)]]),
        cronologia(incidente.aggiornamenti),
        azione('Aggiornamento o commento sul malfunzionamento', true, 'Pubblica l’aggiornamento', false,
            testo => chiama(`${base}/aggiornamenti`, 'POST', { testo })),
        azione('Messaggio finale (facoltativo)', false, 'Segna come risolto', true,
            testo => chiama(`${base}/risoluzione`, 'POST', testo ? { testo } : undefined)));
    return scheda;
}

function schedaManutenzione(manutenzione) {
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    testata.append(el('h3', manutenzione.titolo), etichetta(MANUTENZIONE[manutenzione.stato] ?? ['Programmata', 'programmata']));
    const finestra = el('span');
    finestra.append(quando(manutenzione.inizio), ' – ', quando(manutenzione.fine));
    const base = `manutenzioni/${encodeURIComponent(manutenzione.id)}`;
    const modifica = el('button', 'Modifica la finestra');
    modifica.type = 'button';
    modifica.className = 'secondario';
    modifica.addEventListener('click', () => avviaModifica(manutenzione));
    const comandi = el('div', null, 'comandi azione');
    comandi.append(modifica);
    scheda.append(testata,
        fatti([['Finestra (ora italiana)', finestra], ['Servizi', nomiServizi(manutenzione.componenti)],
            ['Motivo', manutenzione.motivo]]),
        cronologia(manutenzione.aggiornamenti), comandi,
        azione('Aggiornamento sull’intervento', true, 'Pubblica l’aggiornamento', false,
            testo => chiama(`${base}/aggiornamenti`, 'POST', { testo })),
        azione('Messaggio finale (facoltativo)', false, 'Chiudi la manutenzione', true,
            testo => chiama(`${base}/chiusura`, 'POST', testo ? { testo } : undefined)));
    return scheda;
}

function riempi(contenitore, schede, vuoto) {
    contenitore.replaceChildren(...(schede.length ? schede : [el('p', vuoto, 'vuoto')]));
}

function mostra() {
    const dati = stato.dati;
    riempiComponenti();
    if (stato.erroreIncidenti) {
        riempi(pagina.incidenti, [], stato.erroreIncidenti);
    } else {
        riempi(pagina.incidenti, (stato.incidenti ?? []).map(schedaIncidente), 'Nessun incidente in corso.');
    }
    if (dati.manutenzioniDisponibili === false) {
        riempi(pagina.manutenzioni, [], 'L’archivio delle manutenzioni non è leggibile: non si può dire se ce ne siano.');
    } else {
        riempi(pagina.manutenzioni, (dati.manutenzioni ?? []).filter(m => m.stato !== 'CONCLUSA').map(schedaManutenzione),
            'Nessuna manutenzione programmata o in corso.');
    }
}

function avviaModifica(manutenzione) {
    const modulo = pagina.manutenzioneModulo;
    stato.modifica = manutenzione.id;
    modulo.elements.titolo.value = manutenzione.titolo ?? '';
    modulo.elements.motivo.value = manutenzione.motivo ?? '';
    modulo.elements.inizio.value = localeItaliano(manutenzione.inizio);
    modulo.elements.fine.value = localeItaliano(manutenzione.fine);
    stato.originali = {
        inizio: { istante: manutenzione.inizio, campo: modulo.elements.inizio.value },
        fine: { istante: manutenzione.fine, campo: modulo.elements.fine.value },
        componenti: manutenzione.componenti ?? [],
        // La versione letta: il servizio rifiuta il salvataggio se nel frattempo qualcuno l'ha cambiata.
        precedente: { titolo: manutenzione.titolo, motivo: manutenzione.motivo,
            componenti: manutenzione.componenti ?? [], inizio: manutenzione.inizio, fine: manutenzione.fine }
    };
    const scelti = new Set(manutenzione.componenti ?? []);
    modulo.querySelectorAll('[data-componenti] input').forEach(campo => { campo.checked = scelti.has(campo.value); });
    trova('[data-titolo-manutenzione]').textContent = 'Modifica la manutenzione';
    trova('[data-invia-manutenzione]').textContent = 'Salva la modifica';
    trova('[data-annulla-modifica]').hidden = false;
    modulo.scrollIntoView({ block: 'start' });
    modulo.elements.titolo.focus();
}

/**
 * L'istante da inviare per un campo. Se l'operatore non l'ha toccato si rimanda quello originale: ricalcolarlo dai
 * minuti mostrati perderebbe i secondi e, nell'ora che si ripete a ottobre, la prima occorrenza.
 */
function istanteDaInviare(valoreCampo, originale) {
    return originale && valoreCampo === originale.campo ? originale.istante : istanteItaliano(valoreCampo);
}

/**
 * I servizi da inviare. A selezione invariata si rimanda l'elenco originale: il dominio ne confronta anche l'ordine,
 * e quello delle caselle può essere diverso da quello registrato.
 */
function componentiDaInviare(scelti, originali) {
    const stessi = originali && originali.length === scelti.length && scelti.every(id => originali.includes(id));
    return stessi ? originali : scelti;
}

/**
 * Salva la modifica. Se il servizio la rifiuta perché la manutenzione è cambiata nel frattempo, rilegge i dati e
 * chiude il modulo: ripartire dalla versione superata cancellerebbe la modifica dell'altro.
 */
async function modificaManutenzione(id, corpo) {
    try {
        await chiama(`manutenzioni/${encodeURIComponent(id)}`, 'PUT', corpo);
    } catch (errore) {
        if (errore.stato === 409 && await cambiataNelFrattempo(id, corpo.precedente)) terminaModifica();
        throw errore;
    }
}

async function cambiataNelFrattempo(id, precedente) {
    await leggiDati();
    const attuale = (stato.dati?.manutenzioni ?? []).find(manutenzione => manutenzione.id === id);
    if (!attuale || !precedente) return true;
    return attuale.titolo !== precedente.titolo || attuale.motivo !== precedente.motivo
        || attuale.inizio !== precedente.inizio || attuale.fine !== precedente.fine
        || (attuale.componenti ?? []).join() !== precedente.componenti.join();
}

function terminaModifica() {
    stato.modifica = null;
    stato.originali = null;
    pagina.manutenzioneModulo.reset();
    pagina.manutenzioneModulo.querySelectorAll('[data-componenti] input').forEach(campo => { campo.checked = false; });
    trova('[data-titolo-manutenzione]').textContent = 'Pubblica una manutenzione';
    trova('[data-invia-manutenzione]').textContent = 'Pubblica la manutenzione';
    trova('[data-annulla-modifica]').hidden = true;
}

pagina.chiaveModulo.addEventListener('submit', evento => {
    evento.preventDefault();
    impostaChiave(pagina.chiaveCampo.value.trim());
    mostraEsito('');
    void leggiDati();
});

trova('[data-esci]').addEventListener('click', () => impostaChiave(null));
trova('[data-annulla-modifica]').addEventListener('click', terminaModifica);

pagina.nuovoIncidente.addEventListener('submit', evento => {
    evento.preventDefault();
    const modulo = pagina.nuovoIncidente;
    const componenti = componentiScelti(modulo);
    if (!componenti.length) return mostraEsito(MESSAGGI.nessunServizio);
    const corpo = { titolo: modulo.elements.titolo.value.trim(), impatto: modulo.elements.impatto.value, componenti };
    void esegui([...modulo.querySelectorAll('button')], async () => {
        await chiama('incidenti', 'POST', corpo);
        modulo.reset();
    }, 'Incidente aperto: la pagina pubblica lo mostra subito.');
});

pagina.manutenzioneModulo.addEventListener('submit', evento => {
    evento.preventDefault();
    const modulo = pagina.manutenzioneModulo;
    const componenti = componentiScelti(modulo);
    if (!componenti.length) return mostraEsito(MESSAGGI.nessunServizio);
    const inizio = istanteDaInviare(modulo.elements.inizio.value, stato.originali?.inizio);
    const fine = istanteDaInviare(modulo.elements.fine.value, stato.originali?.fine);
    if (!inizio || !fine) return mostraEsito(MESSAGGI.dateNonValide);
    const corpo = { titolo: modulo.elements.titolo.value.trim(), motivo: modulo.elements.motivo.value.trim(),
        componenti: componentiDaInviare(componenti, stato.originali?.componenti), inizio, fine };
    const modifica = stato.modifica;
    const precedente = stato.originali?.precedente;
    void esegui([...modulo.querySelectorAll('button')], async () => {
        if (modifica) await modificaManutenzione(modifica, { ...corpo, precedente });
        else await chiama('manutenzioni', 'POST', corpo);
        terminaModifica();
    }, modifica ? 'Manutenzione modificata.' : 'Manutenzione pubblicata.');
});

impostaChiave(stato.chiave);
void leggiDati();
