/**
 * Pagina pubblica sullo stato dei servizi (#299, #302, #305, #308). Legge il file dei dati pubblici indicato da
 * data-sorgente e mostra riepilogo, servizi, incidenti e manutenzioni. Stati, soglie e scadenze li decide il server:
 * qui si rappresentano con testo e segno, leggibili anche senza distinguere i colori. Nessuna dipendenza dal resto
 * dell'applicazione, così la pagina resta consultabile anche quando PICUS non risponde.
 */
const AGGIORNAMENTO_MS = 60_000;
const FUSO_PREDEFINITO = 'Europe/Rome';
const FORMATO_DATA = { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZoneName: 'short' };

const RIEPILOGO = {
    OPERATIVO: ['Tutti i servizi funzionano', 'ok'],
    DEGRADATO: ['Alcuni servizi sono rallentati', 'attenzione'],
    GUASTO_PARZIALE: ['Alcuni servizi non sono disponibili', 'guasto'],
    INTERRUZIONE: ['I servizi non sono disponibili', 'guasto'],
    MANUTENZIONE: ['Manutenzione in corso', 'manutenzione'],
    RILEVAZIONE_SCADUTA: ['Stato non aggiornato', 'ignoto']
};
const SERVIZIO = {
    OPERATIVO: ['Operativo', 'ok'],
    DEGRADATO: ['Rallentato', 'attenzione'],
    NON_DISPONIBILE: ['Non disponibile', 'guasto'],
    IN_MANUTENZIONE: ['In manutenzione', 'manutenzione'],
    SCONOSCIUTO: ['Stato non rilevato', 'ignoto']
};
const IMPATTO = { MINORE: 'Impatto minore', RILEVANTE: 'Impatto rilevante', CRITICO: 'Impatto critico' };
const MANUTENZIONE = {
    PROGRAMMATA: ['Programmata', 'ignoto'],
    IN_CORSO: ['In corso', 'manutenzione'],
    CONCLUSA: ['Conclusa', 'ok']
};
const MESSAGGI = {
    nonDisponibili: 'Dati sullo stato non disponibili in questo momento. Riprova tra qualche minuto.',
    ultimiDati: 'Nuovi dati non disponibili: restano visibili gli ultimi ricevuti.',
    scaduti: 'L’ultima rilevazione non è recente: lo stato mostrato potrebbe non essere aggiornato.'
};

const el = (tag, testo, classe) => {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = String(testo);
    if (classe) nodo.className = classe;
    return nodo;
};

/** Data e ora leggibili con il nome del fuso, perché chi legge può trovarsi altrove. */
export function dataOra(valore, fuso = FUSO_PREDEFINITO) {
    const data = new Date(valore);
    if (!valore || Number.isNaN(data.getTime())) return '';
    try {
        return new Intl.DateTimeFormat('it-IT', { ...FORMATO_DATA, timeZone: fuso }).format(data);
    } catch (causa) {
        // Un fuso sconosciuto non deve nascondere l'orario: si usa quello italiano, sempre valido.
        if (fuso === FUSO_PREDEFINITO) throw causa;
        return dataOra(valore, FUSO_PREDEFINITO);
    }
}

function tempo(valore, fuso) {
    const nodo = el('time', dataOra(valore, fuso));
    nodo.dateTime = valore;
    return nodo;
}

/** Etichetta di stato: segno e testo insieme, il colore è solo un rinforzo. */
function etichetta([testo, tono]) {
    const nodo = el('span', null, 'etichetta');
    nodo.dataset.tono = tono;
    const segno = el('span', null, 'segno');
    segno.setAttribute('aria-hidden', 'true');
    nodo.append(segno, el('span', testo));
    return nodo;
}

const statoDi = (mappa, valore) => mappa[valore] ?? [valore ?? 'Stato non rilevato', 'ignoto'];

/** La rilevazione è scaduta se lo dice il server o se il file ha superato la validità che il server stesso indica. */
export function rilevazioneScaduta(dati, adesso = Date.now()) {
    if (dati.riepilogo === 'RILEVAZIONE_SCADUTA') return true;
    const validoFinoA = Date.parse(dati.validoFinoA);
    return Number.isFinite(validoFinoA) && adesso > validoFinoA;
}

function nomiServizi(dati, ids) {
    const nomi = new Map((dati.componenti ?? []).map(componente => [componente.id, componente.nome]));
    return (ids ?? []).map(id => nomi.get(id) ?? id).join(', ');
}

function cronologia(aggiornamenti, fuso) {
    const elenco = el('ol', null, 'cronologia');
    const ordinati = [...(aggiornamenti ?? [])].sort((a, b) => Date.parse(b.pubblicatoIl) - Date.parse(a.pubblicatoIl));
    elenco.append(...ordinati.map(aggiornamento => {
        const voce = el('li');
        voce.append(tempo(aggiornamento.pubblicatoIl, fuso), el('p', aggiornamento.testo));
        return voce;
    }));
    return elenco;
}

function fatti(coppie) {
    const lista = el('dl', null, 'fatti');
    for (const [termine, valore] of coppie) {
        if (valore == null || valore === '') continue;
        const coppia = el('div');
        const descrizione = el('dd');
        descrizione.append(valore);
        coppia.append(el('dt', termine), descrizione);
        lista.append(coppia);
    }
    return lista;
}

function schedaIncidente(incidente, dati) {
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    const risolto = Boolean(incidente.risoltoIl);
    testata.append(el('h3', incidente.titolo), etichetta(risolto ? ['Risolto', 'ok'] : [IMPATTO[incidente.impatto] ?? 'In corso', 'guasto']));
    scheda.append(testata, fatti([
        ['Servizi', nomiServizi(dati, incidente.componenti)],
        ['Inizio', tempo(incidente.iniziatoIl)],
        ['Risolto', risolto ? tempo(incidente.risoltoIl) : null]
    ]), cronologia(incidente.aggiornamenti));
    return scheda;
}

function schedaManutenzione(manutenzione, dati) {
    const fuso = manutenzione.fusoOrario || FUSO_PREDEFINITO;
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    testata.append(el('h3', manutenzione.titolo), etichetta(statoDi(MANUTENZIONE, manutenzione.stato)));
    const finestra = el('span');
    finestra.append(tempo(manutenzione.inizio, fuso), ' – ', tempo(manutenzione.fine, fuso));
    scheda.append(testata, fatti([
        ['Finestra', finestra],
        ['Fuso orario', fuso],
        ['Servizi', nomiServizi(dati, manutenzione.componenti)],
        ['Motivo', manutenzione.motivo]
    ]), cronologia(manutenzione.aggiornamenti, fuso));
    return scheda;
}

function riempi(contenitore, schede, vuoto) {
    contenitore.replaceChildren(...(schede.length ? schede : [el('p', vuoto, 'vuoto')]));
}

const piuRecenti = chiave => (a, b) => (Date.parse(b[chiave]) || 0) - (Date.parse(a[chiave]) || 0);

/** Disegna la pagina dai dati pubblici. */
export function disegna(pagina, dati, adesso = Date.now()) {
    const scaduta = rilevazioneScaduta(dati, adesso);
    const [testo, tono] = scaduta ? RIEPILOGO.RILEVAZIONE_SCADUTA : statoDi(RIEPILOGO, dati.riepilogo);
    pagina.riepilogo.dataset.stato = tono;
    pagina.riepilogoTesto.textContent = testo;
    pagina.riepilogoOrario.replaceChildren(...(dati.ultimaRilevazione ? ['Ultima rilevazione: ', tempo(dati.ultimaRilevazione)] : []));
    mostraAvviso(pagina, scaduta ? MESSAGGI.scaduti : '');

    pagina.servizi.replaceChildren(...(dati.componenti ?? []).map(componente => {
        const voce = el('li', null, 'servizio');
        const nome = el('div', null, 'servizio-nome');
        nome.append(el('strong', componente.nome));
        if (componente.rilevatoIl) nome.append(el('span', `Rilevato: ${dataOra(componente.rilevatoIl)}`, 'meta'));
        voce.append(nome, etichetta(scaduta ? SERVIZIO.SCONOSCIUTO : statoDi(SERVIZIO, componente.stato)));
        return voce;
    }));

    const incidenti = dati.incidenti ?? [];
    const manutenzioni = dati.manutenzioni ?? [];
    riempi(pagina.incidenti, incidenti.filter(i => !i.risoltoIl).sort(piuRecenti('iniziatoIl')).map(i => schedaIncidente(i, dati)),
        'Nessun incidente in corso.');
    riempi(pagina.manutenzioni, manutenzioni.filter(m => m.stato !== 'CONCLUSA').sort((a, b) => Date.parse(a.inizio) - Date.parse(b.inizio))
        .map(m => schedaManutenzione(m, dati)), 'Nessuna manutenzione programmata.');
    const storico = [
        ...incidenti.filter(i => i.risoltoIl).map(i => ({ quando: i.risoltoIl, scheda: schedaIncidente(i, dati) })),
        ...manutenzioni.filter(m => m.stato === 'CONCLUSA').map(m => ({ quando: m.fine, scheda: schedaManutenzione(m, dati) }))
    ].sort(piuRecenti('quando'));
    riempi(pagina.storico, storico.map(voce => voce.scheda), 'Nessun incidente o manutenzione conclusi di recente.');
}

function mostraAvviso(pagina, testo) {
    pagina.avviso.textContent = testo;
    pagina.avviso.hidden = !testo;
}

function nonDisponibili(pagina, giaMostrati) {
    if (giaMostrati) {
        mostraAvviso(pagina, MESSAGGI.ultimiDati);
        return;
    }
    pagina.riepilogo.dataset.stato = 'ignoto';
    pagina.riepilogoTesto.textContent = 'Stato non disponibile';
    mostraAvviso(pagina, MESSAGGI.nonDisponibili);
}

export function avviaPagina(documento = document) {
    const parte = nome => documento.querySelector(`[data-${nome}]`);
    const pagina = {
        riepilogo: parte('riepilogo'), riepilogoTesto: parte('riepilogo-testo'), riepilogoOrario: parte('riepilogo-orario'),
        avviso: parte('avviso'), servizi: parte('servizi'), incidenti: parte('incidenti'),
        manutenzioni: parte('manutenzioni'), storico: parte('storico')
    };
    const { sorgente = 'stato.json', accesso } = documento.body.dataset;
    if (accesso) parte('link-accesso').href = accesso;
    let mostrati = false;

    async function carica() {
        try {
            const risposta = await fetch(sorgente, { cache: 'no-store', headers: { Accept: 'application/json' } });
            if (!risposta.ok) throw new Error(String(risposta.status));
            const dati = await risposta.json();
            if (!dati || typeof dati !== 'object') throw new Error('formato');
            disegna(pagina, dati);
            mostrati = true;
        } catch {
            nonDisponibili(pagina, mostrati);
        } finally {
            pagina.riepilogo.setAttribute('aria-busy', 'false');
        }
    }

    setInterval(() => { if (!documento.hidden) void carica(); }, AGGIORNAMENTO_MS);
    documento.addEventListener('visibilitychange', () => { if (!documento.hidden) void carica(); });
    return carica();
}

if (typeof document !== 'undefined' && document.body?.dataset?.sorgente) void avviaPagina();
