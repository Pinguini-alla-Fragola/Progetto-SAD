/**
 * Pagina pubblica sullo stato dei servizi (#299, #302, #305, #308). Legge il file dei dati pubblici indicato da
 * data-sorgente e mostra riepilogo, servizi, incidenti e manutenzioni. Stati, soglie e scadenze li decide il server:
 * qui si rappresentano con testo e segno, leggibili anche senza distinguere i colori. Nessuna dipendenza dal resto
 * dell'applicazione, così la pagina resta consultabile anche quando PICUS non risponde.
 */
const AGGIORNAMENTO_MS = 60_000;
const AGGIORNAMENTO = 'La pagina si aggiorna ogni minuto.';
const FUSO_PREDEFINITO = 'Europe/Rome';
const GIORNO = { day: 'numeric', month: 'short', year: 'numeric' };
const ORA = { hour: '2-digit', minute: '2-digit' };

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

/**
 * Formato in italiano nel fuso indicato. Gli orari italiani non portano il fuso, che la pagina dichiara una volta;
 * gli altri sì, perché chi legge può trovarsi altrove. Un fuso sconosciuto ricade su quello italiano.
 */
function formato(opzioni, fuso) {
    const conNome = fuso === FUSO_PREDEFINITO ? {} : { timeZoneName: 'short' };
    try {
        return new Intl.DateTimeFormat('it-IT', { ...opzioni, ...conNome, timeZone: fuso });
    } catch (causa) {
        if (fuso === FUSO_PREDEFINITO) throw causa;
        return formato(opzioni, FUSO_PREDEFINITO);
    }
}

const istante = valore => {
    const data = new Date(valore);
    return valore && !Number.isNaN(data.getTime()) ? data : null;
};

/** "5 dic 2026, 09:00" nell'ora italiana; negli altri fusi segue il nome del fuso. */
export function dataOra(valore, fuso = FUSO_PREDEFINITO) {
    const data = istante(valore);
    return data ? formato({ ...GIORNO, ...ORA }, fuso).format(data) : '';
}

/**
 * Finestra di una manutenzione con il suo fuso: "6 dic 2026, 22:00–23:30 (ora italiana)" nello stesso giorno, le due
 * date intere altrimenti. Negli altri fusi il nome del fuso segue l'orario.
 */
export function finestra(inizio, fine, fuso = FUSO_PREDEFINITO) {
    const zona = formato(GIORNO, fuso).resolvedOptions().timeZone;
    const testo = intervallo(istante(inizio), istante(fine), zona);
    return testo && zona === FUSO_PREDEFINITO ? `${testo} (ora italiana)` : testo;
}

function intervallo(da, a, zona) {
    if (!da || !a) return [da, a].filter(Boolean).map(data => dataOra(data, zona)).join(' – ');
    const senzaNome = opzioni => new Intl.DateTimeFormat('it-IT', { ...opzioni, timeZone: zona });
    const giorno = senzaNome(GIORNO);
    if (giorno.format(da) !== giorno.format(a)) return `${dataOra(da, zona)} – ${dataOra(a, zona)}`;
    return `${giorno.format(da)}, ${senzaNome(ORA).format(da)}–${formato(ORA, zona).format(a)}`;
}

function tempo(valore, fuso) {
    const nodo = el('time', dataOra(valore, fuso));
    nodo.dateTime = valore;
    return nodo;
}

const SVG = 'http://www.w3.org/2000/svg';

/** Segno grafico dello stato, dai simboli della pagina: la forma cambia insieme al tono. */
function segno(tono) {
    const svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('class', 'segno');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    const uso = document.createElementNS(SVG, 'use');
    uso.setAttribute('href', `#segno-${tono}`);
    svg.append(uso);
    return svg;
}

/** Etichetta di stato: segno e testo insieme, il colore è solo un rinforzo. */
function etichetta([testo, tono]) {
    const nodo = el('span', null, 'etichetta');
    nodo.dataset.tono = tono;
    nodo.append(segno(tono), el('span', testo));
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
    testata.append(el('h3', incidente.titolo), etichetta(risolto ? ['Risolto', 'ok'] : IMPATTO[incidente.impatto] ?? ['In corso', 'guasto']));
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
    const quando = el('time', finestra(manutenzione.inizio, manutenzione.fine, fuso));
    quando.dateTime = manutenzione.inizio ?? '';
    scheda.append(testata, fatti([
        ['Finestra', quando],
        ['Servizi', nomiServizi(dati, manutenzione.componenti)],
        ['Motivo', manutenzione.motivo]
    ]), cronologia(manutenzione.aggiornamenti, fuso));
    return scheda;
}

function riempi(contenitore, schede, vuoto) {
    contenitore.replaceChildren(...(schede.length ? schede : [el('p', vuoto, 'vuoto')]));
}

const piuRecenti = chiave => (a, b) => (Date.parse(b[chiave]) || 0) - (Date.parse(a[chiave]) || 0);

const NUMERO_GIORNI = 90;
const GIORNO_MS = 86_400_000;
const SOGLIA_ROSSO_MS = 15 * 60_000;
const giornoItaliano = new Intl.DateTimeFormat('sv-SE', {
    timeZone: FUSO_PREDEFINITO, year: 'numeric', month: '2-digit', day: '2-digit'
});
const oraItaliana = new Intl.DateTimeFormat('it-IT', { timeZone: FUSO_PREDEFINITO, hour: '2-digit', hourCycle: 'h23' });
const etichettaData = new Intl.DateTimeFormat('it-IT', { ...GIORNO, timeZone: 'UTC' });

/** A mezzanotte UTC Roma è all'una o alle due. L'ora locale dà lo scarto dalla mezzanotte italiana di quella data. */
function mezzanotteItaliana(dataUtc) {
    return dataUtc - Number(oraItaliana.format(dataUtc)) * 3_600_000;
}

/** Calcola separatamente le due mezzanotti: nei cambi d'ora il giorno italiano dura 23 o 25 ore. */
function calendario(adesso) {
    const oggi = Date.parse(giornoItaliano.format(adesso) + 'T00:00:00Z');
    return Array.from({ length: NUMERO_GIORNI }, (_, i) => {
        const data = oggi - (NUMERO_GIORNI - 1 - i) * GIORNO_MS;
        return {
            chiave: new Date(data).toISOString().slice(0, 10), testo: etichettaData.format(data),
            inizio: mezzanotteItaliana(data), fine: mezzanotteItaliana(data + GIORNO_MS)
        };
    });
}

/** Una riga ha un solo punto di ingresso con Tab. Ogni pulsante identifica una data, anche senza campioni. */
function andamento(componente, date, dati, adesso) {
    const grafico = el('div', null, 'andamento');
    const barre = el('div', null, 'giorni');
    barre.setAttribute('role', 'group');
    barre.setAttribute('aria-label', 'Disponibilità giornaliera · ' + componente.nome);
    const scheda = el('div', null, 'scheda-giorno');
    scheda.id = 'dettaglio-' + componente.id;
    scheda.hidden = true;
    const rilevazione = istante(componente.rilevatoIl);
    const giornoCampione = rilevazione && giornoItaliano.format(rilevazione);
    for (const giorno of date) {
        const campione = componente.giorni == null && giorno.chiave === giornoCampione
            ? componente.stato : componente.giorni?.[giorno.chiave];
        const { incidenti, manutenzioni } = eventiNelGiorno(dati, componente.id, giorno, adesso);
        const rilevante = durataRilevante(incidenti);
        const stato = statoDelGiorno(campione, incidenti, manutenzioni, rilevante);
        const [testo, tono] = statoDi(SERVIZIO, stato);
        const barra = el('button', null, 'giorno');
        barra.type = 'button';
        barra.tabIndex = giorno === date.at(-1) ? 0 : -1;
        barra.dataset.servizio = componente.id;
        barra.dataset.giorno = giorno.chiave;
        barra.dataset.stato = stato;
        barra.dataset.tono = tono === 'guasto' && rilevante < SOGLIA_ROSSO_MS ? 'attenzione' : tono;
        barra.setAttribute('aria-label', giorno.testo + ' · ' + testo + (rilevante ? ' · ' + durata(rilevante) : ''));
        barra.setAttribute('aria-expanded', 'false');
        barra.setAttribute('aria-controls', scheda.id);
        barre.append(barra);
    }
    const scala = el('div', null, 'scala');
    scala.append(el('span', `${date.length} giorni`), el('span', 'Oggi'));
    grafico.append(barre, scheda);
    return [grafico, scala];
}

/** Intersezione di due intervalli semiaperti: una risoluzione a mezzanotte appartiene al giorno precedente. */
function intervalloNelGiorno(inizio, fine, giorno) {
    const da = Math.max(Date.parse(inizio), giorno.inizio);
    const a = Math.min(fine, giorno.fine);
    return a > da ? { da, a } : null;
}

function eventiNelGiorno(dati, componente, giorno, adesso) {
    const pertinente = evento => !evento.componenti?.length || evento.componenti.includes(componente);
    const incidenti = (dati.incidenti ?? []).filter(pertinente).flatMap(incidente => {
        const fine = incidente.risoltoIl ? Date.parse(incidente.risoltoIl) : adesso;
        const intervallo = intervalloNelGiorno(incidente.iniziatoIl, fine, giorno);
        return intervallo ? [{ incidente, ...intervallo }] : [];
    });
    const manutenzioni = (dati.manutenzioni ?? []).filter(intervento => {
        const fine = intervento.stato === 'IN_CORSO' && !intervento.fine ? adesso : Date.parse(intervento.fine);
        return pertinente(intervento) && intervalloNelGiorno(intervento.inizio, fine, giorno);
    });
    return { incidenti, manutenzioni };
}

/** Un guasto riportato dal team e dalla sonda nello stesso orario conta una volta sola. */
function durataRilevante(incidenti) {
    const intervalli = incidenti.filter(({ incidente }) => ['RILEVANTE', 'CRITICO'].includes(incidente.impatto))
        .sort((a, b) => a.da - b.da);
    let fineCoperta = -Infinity;
    let totale = 0;
    for (const { da, a } of intervalli) {
        totale += Math.max(0, a - Math.max(da, fineCoperta));
        fineCoperta = Math.max(a, fineCoperta);
    }
    return totale;
}

function statoDelGiorno(campione, incidenti, manutenzioni, rilevante) {
    if (rilevante || campione === 'NON_DISPONIBILE') return 'NON_DISPONIBILE';
    if (incidenti.length || campione === 'DEGRADATO') return 'DEGRADATO';
    if (manutenzioni.some(m => m.stato === 'IN_CORSO' || m.stato === 'CONCLUSA')) return 'IN_MANUTENZIONE';
    return campione ?? 'SCONOSCIUTO';
}

function durata(ms) {
    if (ms < 60_000) return '< 1 min';
    const minuti = Math.floor(ms / 60_000);
    const ore = Math.floor(minuti / 60);
    return [ore && ore + ' h', minuti % 60 && minuti % 60 + ' min'].filter(Boolean).join(' ');
}

/** Mostra solo eventi pubblici dello stesso servizio (o globali) che interessano il giorno scelto. */
function contenutoGiorno(scheda, barra, giorno, componente, dati, adesso) {
    const data = el('time', giorno.testo);
    data.dateTime = giorno.chiave;
    const testata = el('div', null, 'data-giorno');
    testata.append(data, el('span', componente.nome));
    const stato = barra.dataset.stato;
    const badge = etichetta(statoDi(SERVIZIO, stato));
    const eventi = el('ul', null, 'eventi-giorno');
    const { incidenti, manutenzioni } = eventiNelGiorno(dati, componente.id, giorno, adesso);
    function aggiungi(titolo, dettaglio) {
        const voce = el('li');
        voce.append(el('span', titolo), el('small', dettaglio));
        eventi.append(voce);
    }
    for (const { incidente, da, a } of incidenti) {
        aggiungi(incidente.titolo, durata(a - da));
    }
    for (const intervento of manutenzioni) {
        aggiungi(intervento.titolo, 'Manutenzione');
    }
    scheda.replaceChildren(testata, badge);
    const rilevante = durataRilevante(incidenti);
    if (rilevante) scheda.append(el('p', 'Durata dei disservizi rilevanti e critici · ' + durata(rilevante)));
    if (eventi.children.length) {
        scheda.append(el('p', 'Eventi correlati', 'titolo-eventi'), eventi);
    } else if (stato === 'OPERATIVO') {
        scheda.append(el('p', 'Nessun problema segnalato in questo giorno.'));
    }
    const navigazione = el('div', null, 'navigazione-giorni');
    for (const [verso, testo, vicina] of [
        ['precedente', 'Giorno precedente', barra.previousElementSibling],
        ['successivo', 'Giorno successivo', barra.nextElementSibling]
    ]) {
        const pulsante = el('button', testo);
        pulsante.type = 'button';
        pulsante.dataset.verso = verso;
        pulsante.disabled = !vicina;
        navigazione.append(pulsante);
    }
    scheda.append(navigazione);
}

function chiudiGiorno(pagina) {
    if (!pagina.giornoAperto) return;
    const { barra, scheda } = pagina.giornoAperto;
    barra.setAttribute('aria-expanded', 'false');
    barra.removeAttribute('aria-describedby');
    scheda.hidden = true;
    pagina.giornoAperto = null;
}

function apriGiorno(pagina, barra) {
    chiudiGiorno(pagina);
    const { date, dati, adesso } = pagina.disponibilita;
    const indice = date.findIndex(g => g.chiave === barra.dataset.giorno);
    const componente = dati.componenti.find(c => c.id === barra.dataset.servizio);
    const scheda = barra.closest('.andamento').querySelector('.scheda-giorno');
    contenutoGiorno(scheda, barra, date[indice], componente, dati, adesso);
    scheda.style.setProperty('--posizione', `${(indice + .5) / date.length * 100}%`);
    scheda.hidden = false;
    const area = barra.getBoundingClientRect();
    const sotto = window.innerHeight - area.bottom;
    scheda.classList.toggle('sopra', sotto < scheda.offsetHeight + 8 && area.top > sotto);
    barra.setAttribute('aria-expanded', 'true');
    barra.setAttribute('aria-describedby', scheda.id);
    pagina.giornoAperto = { barra, scheda };
}

function focalizzaBarra(barra) {
    const precedente = barra.parentElement.querySelector('[tabindex="0"]');
    if (precedente) precedente.tabIndex = -1;
    barra.tabIndex = 0;
    barra.focus({ preventScroll: true });
}

/** Dopo la navigazione o un aggiornamento ripristina il focus sul comando utilizzato, se ancora disponibile. */
function focalizzaComando(pagina, verso) {
    if (!verso) return;
    const comandi = pagina.giornoAperto.scheda.querySelectorAll('[data-verso]');
    const destinazione = [...comandi].find(c => c.dataset.verso === verso && !c.disabled)
        ?? [...comandi].find(c => !c.disabled);
    destinazione?.focus({ preventScroll: true });
}

/** Gli ascoltatori risiedono sul contenitore stabile, anche quando il monitor aggiorna tutti i campioni. */
function collegaGiorni(pagina, documento) {
    pagina.servizi.addEventListener('click', evento => {
        const verso = evento.target.closest('[data-verso]')?.dataset.verso;
        if (verso && pagina.giornoAperto) {
            const attuale = pagina.giornoAperto.barra;
            const vicina = verso === 'precedente' ? attuale.previousElementSibling : attuale.nextElementSibling;
            if (vicina) {
                focalizzaBarra(vicina);
                apriGiorno(pagina, vicina);
                focalizzaComando(pagina, verso);
            }
            return;
        }
        const barra = evento.target.closest('.giorno');
        if (!barra) return;
        focalizzaBarra(barra);
        if (pagina.giornoAperto?.barra === barra) chiudiGiorno(pagina);
        else apriGiorno(pagina, barra);
    });
    pagina.servizi.addEventListener('keydown', evento => {
        const barra = evento.target.closest('.giorno');
        if (!barra) return;
        const giorni = barra.parentElement;
        const destinazioni = {
            ArrowLeft: barra.previousElementSibling, ArrowRight: barra.nextElementSibling,
            Home: giorni.firstElementChild, End: giorni.lastElementChild
        };
        if (!Object.hasOwn(destinazioni, evento.key)) return;
        evento.preventDefault();
        const successiva = destinazioni[evento.key];
        if (!successiva) return;
        focalizzaBarra(successiva);
        if (pagina.giornoAperto) apriGiorno(pagina, successiva);
    });
    const chiudiFuori = evento => {
        const grafico = pagina.giornoAperto?.barra.closest('.andamento');
        if (grafico && !grafico.contains(evento.target)) chiudiGiorno(pagina);
    };
    documento.addEventListener('pointerdown', chiudiFuori);
    documento.addEventListener('focusin', chiudiFuori);
    documento.addEventListener('keydown', evento => {
        if (evento.key === 'Escape' && pagina.giornoAperto) {
            focalizzaBarra(pagina.giornoAperto.barra);
            chiudiGiorno(pagina);
        }
    });
}

function rigaServizio(componente, dati, scaduta, date, adesso) {
    const voce = el('li', null, 'servizio');
    const testata = el('div', null, 'servizio-testata');
    const nome = el('div', null, 'servizio-nome');
    nome.append(el('strong', componente.nome));
    if (Date.parse(dati.ultimaRilevazione) - Date.parse(componente.rilevatoIl) > 2 * AGGIORNAMENTO_MS) {
        nome.append(el('span', `Rilevato: ${dataOra(componente.rilevatoIl)}`, 'meta'));
    }
    testata.append(nome, etichetta(scaduta ? SERVIZIO.SCONOSCIUTO : statoDi(SERVIZIO, componente.stato)));
    voce.append(testata, ...andamento(componente, date, dati, adesso));
    return voce;
}

/** Conserva i pulsanti durante gli aggiornamenti periodici, compreso quello che ha il focus. */
function aggiornaFiltri(pagina, componenti) {
    if (!pagina.filtri) return;
    if (!componenti.some(c => c.id === pagina.filtro)) pagina.filtro = '';
    const opzioni = [['', 'Tutti i servizi'], ...componenti.map(c => [c.id, c.nome])];
    const chiave = JSON.stringify(opzioni);
    if (pagina.chiaveFiltri !== chiave) {
        pagina.chiaveFiltri = chiave;
        pagina.filtri.replaceChildren(...opzioni.map(([id, testo]) => {
            const pulsante = el('button', testo);
            pulsante.type = 'button';
            pulsante.dataset.id = id;
            pulsante.addEventListener('click', () => {
                pagina.filtro = id;
                pagina.aggiornaVista();
            });
            return pulsante;
        }));
    }
    for (const pulsante of pagina.filtri.children) {
        pulsante.setAttribute('aria-pressed', String(pulsante.dataset.id === pagina.filtro));
    }
}

/** Divide un evento concluso per giorno di aggiornamento, includendo il giorno di chiusura anche senza una nota. */
function giorniEvento(evento, fine, scheda, dati) {
    const gruppi = new Map();
    function giorno(quando) {
        const data = istante(quando);
        const chiave = data ? giornoItaliano.format(data) : '';
        if (!gruppi.has(chiave)) gruppi.set(chiave, { quando, chiave, aggiornamenti: [] });
        const gruppo = gruppi.get(chiave);
        if (Date.parse(quando) > Date.parse(gruppo.quando)) gruppo.quando = quando;
        return gruppo;
    }
    giorno(fine);
    for (const aggiornamento of evento.aggiornamenti ?? []) {
        giorno(aggiornamento.pubblicatoIl).aggiornamenti.push(aggiornamento);
    }
    return [...gruppi.values()].map(({ quando, chiave, aggiornamenti }) => ({
        quando, chiave, scheda: scheda({ ...evento, aggiornamenti }, dati)
    }));
}

/** Testi per gli archivi che il servizio non è riuscito a leggere: l'elenco vuoto non vuol dire «nessuno». */
const NON_DISPONIBILI = Object.freeze({
    incidenti: 'Incidenti non disponibili in questo momento: non si può dire se ce ne siano in corso.',
    manutenzioni: 'Manutenzioni non disponibili in questo momento: non si può dire se ce ne siano in programma.',
    conclusi: {
        incidenti: 'Gli incidenti conclusi non sono disponibili in questo momento.',
        manutenzioni: 'Le manutenzioni concluse non sono disponibili in questo momento.',
        entrambi: 'Incidenti e manutenzioni conclusi non sono disponibili in questo momento.'
    }
});

/** Lo storico dice quale parte manca; se entrambe ci sono, nessuna nota. */
function notaConclusi(incidentiLetti, manutenzioniLette) {
    if (!incidentiLetti && !manutenzioniLette) return NON_DISPONIBILI.conclusi.entrambi;
    if (!incidentiLetti) return NON_DISPONIBILI.conclusi.incidenti;
    return manutenzioniLette ? '' : NON_DISPONIBILI.conclusi.manutenzioni;
}

function mostraEventi(pagina, dati) {
    const pertinente = evento => !pagina.filtro || !evento.componenti?.length || evento.componenti.includes(pagina.filtro);
    const incidenti = (dati.incidenti ?? []).filter(pertinente);
    const manutenzioni = (dati.manutenzioni ?? []).filter(pertinente);
    // Un archivio illeggibile arriva come elenco vuoto con l'indicatore a false (#496).
    const incidentiLetti = dati.incidentiDisponibili !== false;
    const manutenzioniLette = dati.manutenzioniDisponibili !== false;
    riempi(pagina.incidenti, incidenti.filter(i => !i.risoltoIl).sort(piuRecenti('iniziatoIl')).map(i => schedaIncidente(i, dati)),
        incidentiLetti ? 'Nessun incidente in corso.' : NON_DISPONIBILI.incidenti);
    riempi(pagina.manutenzioni, manutenzioni.filter(m => m.stato !== 'CONCLUSA').sort((a, b) => Date.parse(a.inizio) - Date.parse(b.inizio))
        .map(m => schedaManutenzione(m, dati)), manutenzioniLette ? 'Nessuna manutenzione programmata.' : NON_DISPONIBILI.manutenzioni);
    const eventi = [
        ...incidenti.filter(i => i.risoltoIl).flatMap(i => giorniEvento(i, i.risoltoIl, schedaIncidente, dati)),
        ...manutenzioni.filter(m => m.stato === 'CONCLUSA').flatMap(m => giorniEvento(m, m.fine, schedaManutenzione, dati))
    ].sort(piuRecenti('quando'));
    const gruppi = new Map();
    for (const { quando, chiave, scheda } of eventi) {
        if (!gruppi.has(chiave)) {
            const gruppo = el('div');
            gruppo.append(el('p', chiave ? formato(GIORNO, FUSO_PREDEFINITO).format(Date.parse(quando)) : 'Data non disponibile', 'data-storico'));
            gruppi.set(chiave, gruppo);
        }
        gruppi.get(chiave).append(scheda);
    }
    const nota = notaConclusi(incidentiLetti, manutenzioniLette);
    if (!nota) {
        riempi(pagina.storico, [...gruppi.values()], 'Nessun incidente o manutenzione conclusi di recente.');
        return;
    }
    pagina.storico.replaceChildren(...gruppi.values(), el('p', nota, 'vuoto'));
}

/** Disegna la pagina dai dati pubblici. Il filtro riguarda servizi ed eventi, il riepilogo è sempre globale. */
export function disegna(pagina, dati, adesso = Date.now()) {
    const scaduta = rilevazioneScaduta(dati, adesso);
    const componenti = dati.componenti ?? [];
    aggiornaFiltri(pagina, componenti);
    const [testo, tono] = scaduta ? RIEPILOGO.RILEVAZIONE_SCADUTA : statoDi(RIEPILOGO, dati.riepilogo);
    mostraRiepilogo(pagina, pagina.filtro ? `Stato complessivo · ${testo}` : testo, tono);
    pagina.riepilogoOrario.replaceChildren(...(dati.ultimaRilevazione ? ['Ultima rilevazione: ', tempo(dati.ultimaRilevazione), ` (ora italiana). ${AGGIORNAMENTO}`] : [AGGIORNAMENTO]));
    mostraAvviso(pagina, scaduta ? MESSAGGI.scaduti : '');

    const attivo = document.activeElement;
    const aperto = pagina.giornoAperto?.barra;
    chiudiGiorno(pagina);
    const date = calendario(adesso);
    pagina.disponibilita = { dati, adesso, date };
    pagina.servizi.replaceChildren(...componenti.filter(c => !pagina.filtro || c.id === pagina.filtro)
        .map(c => rigaServizio(c, dati, scaduta, date, adesso)));
    if (attivo?.dataset.giorno || aperto) {
        const barre = [...pagina.servizi.querySelectorAll('.giorno')];
        const ritrova = prima => barre.find(b => b.dataset.servizio === prima?.dataset.servizio
                && b.dataset.giorno === prima?.dataset.giorno);
        const focus = ritrova(attivo);
        if (focus) focalizzaBarra(focus);
        const selezionata = ritrova(aperto);
        if (selezionata) {
            if (attivo?.dataset.verso) focalizzaBarra(selezionata);
            apriGiorno(pagina, selezionata);
            focalizzaComando(pagina, attivo?.dataset.verso);
        }
    }
    mostraEventi(pagina, dati);
    for (const sezione of pagina.sezioni ?? []) sezione.hidden = false;
}

function mostraRiepilogo(pagina, testo, tono) {
    pagina.riepilogo.dataset.stato = tono;
    pagina.riepilogoSegno?.setAttribute('href', `#segno-${tono}`);
    pagina.riepilogoTesto.textContent = testo;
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
    mostraRiepilogo(pagina, 'Stato non disponibile', 'ignoto');
    mostraAvviso(pagina, MESSAGGI.nonDisponibili);
}

export function avviaPagina(documento = document) {
    const parte = nome => documento.querySelector(`[data-${nome}]`);
    const pagina = {
        riepilogo: parte('riepilogo'), riepilogoSegno: parte('riepilogo-segno'), riepilogoTesto: parte('riepilogo-testo'),
        riepilogoOrario: parte('riepilogo-orario'),
        filtri: parte('filtri'), sezioni: documento.querySelectorAll?.('[data-con-dati]'),
        avviso: parte('avviso'), servizi: parte('servizi'), incidenti: parte('incidenti'),
        manutenzioni: parte('manutenzioni'), storico: parte('storico')
    };
    collegaGiorni(pagina, documento);
    const { sorgente = 'stato.json', accesso } = documento.body.dataset;
    if (accesso) parte('link-accesso').href = accesso;
    let ultimiDati;
    let inCaricamento = false;
    let letturaFallita = false;
    pagina.aggiornaVista = () => {
        if (ultimiDati) disegna(pagina, ultimiDati);
        if (letturaFallita) nonDisponibili(pagina, Boolean(ultimiDati));
    };

    async function carica() {
        if (inCaricamento) return;
        inCaricamento = true;
        try {
            const risposta = await fetch(sorgente, { cache: 'no-store', headers: { Accept: 'application/json' } });
            if (!risposta.ok) throw new Error(String(risposta.status));
            const dati = await risposta.json();
            if (!dati || typeof dati.riepilogo !== 'string' || !Array.isArray(dati.componenti)) throw new Error('formato');
            ultimiDati = dati;
            letturaFallita = false;
        } catch {
            letturaFallita = true;
        } finally {
            inCaricamento = false;
            pagina.aggiornaVista();
            pagina.riepilogo.setAttribute('aria-busy', 'false');
        }
    }

    setInterval(() => { if (!documento.hidden) void carica(); }, AGGIORNAMENTO_MS);
    documento.addEventListener('visibilitychange', () => { if (!documento.hidden) void carica(); });
    return carica();
}

if (typeof document !== 'undefined' && document.body?.dataset?.sorgente) void avviaPagina();
