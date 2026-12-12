/**
 * Andamento di 90 giorni per servizio nella pagina pubblica: calendario italiano, barre giornaliere, scheda del giorno
 * e navigazione da tastiera. Modulo senza stato: lo stato della vista sta nell'oggetto `pagina` che riceve.
 */
import { el, etichetta, FUSO_PREDEFINITO, SERVIZIO, statoDi } from './vista.js';

const NUMERO_GIORNI = 90;
const GIORNO_MS = 86_400_000;
/** Da questa durata complessiva di disservizi rilevanti o critici la barra del giorno è rossa invece che ambra. */
const SOGLIA_ROSSO_MS = 15 * 60_000;
export const giornoItaliano = new Intl.DateTimeFormat('sv-SE', {
    timeZone: FUSO_PREDEFINITO, year: 'numeric', month: '2-digit', day: '2-digit'
});
const oraItaliana = new Intl.DateTimeFormat('it-IT', { timeZone: FUSO_PREDEFINITO, hour: '2-digit', hourCycle: 'h23' });
const etichettaData = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });

const istante = valore => {
    const data = new Date(valore);
    return valore && !Number.isNaN(data.getTime()) ? data : null;
};

/** A mezzanotte UTC Roma è all'una o alle due. L'ora locale dà lo scarto dalla mezzanotte italiana di quella data. */
function mezzanotteItaliana(dataUtc) {
    return dataUtc - Number(oraItaliana.format(dataUtc)) * 3_600_000;
}

/** Calcola separatamente le due mezzanotti: nei cambi d'ora il giorno italiano dura 23 o 25 ore. */
export function calendario(adesso) {
    const oggi = Date.parse(giornoItaliano.format(adesso) + 'T00:00:00Z');
    return Array.from({ length: NUMERO_GIORNI }, (_, i) => {
        const data = oggi - (NUMERO_GIORNI - 1 - i) * GIORNO_MS;
        return {
            chiave: new Date(data).toISOString().slice(0, 10), testo: etichettaData.format(data),
            inizio: mezzanotteItaliana(data), fine: mezzanotteItaliana(data + GIORNO_MS)
        };
    });
}

/** Il campione confermato di un giorno. Senza storico il campione corrente vale solo per il suo giorno. */
function campioneDelGiorno(componente, giorno, giornoCampione) {
    if (componente.giorni == null) return giorno.chiave === giornoCampione ? componente.stato : undefined;
    return componente.giorni[giorno.chiave];
}

/** Lo stato della barra unisce il campione confermato con gli incidenti e le manutenzioni del giorno. */
function statoDelGiorno(campione, incidenti, manutenzioni, rilevante) {
    if (rilevante || campione === 'NON_DISPONIBILE') return 'NON_DISPONIBILE';
    if (incidenti.length || campione === 'DEGRADATO') return 'DEGRADATO';
    if (manutenzioni.some(m => m.stato === 'IN_CORSO' || m.stato === 'CONCLUSA')) return 'IN_MANUTENZIONE';
    return campione ?? 'SCONOSCIUTO';
}

function barraGiorno(componente, giorno, stato, rilevante, ultimo, idScheda) {
    const [testo, tono] = statoDi(SERVIZIO, stato);
    const barra = el('button', null, 'giorno');
    barra.type = 'button';
    barra.tabIndex = ultimo ? 0 : -1;
    barra.dataset.servizio = componente.id;
    barra.dataset.giorno = giorno.chiave;
    barra.dataset.stato = stato;
    barra.dataset.tono = tono === 'guasto' && rilevante < SOGLIA_ROSSO_MS ? 'attenzione' : tono;
    barra.setAttribute('aria-label', giorno.testo + ' · ' + testo + (rilevante ? ' · ' + durata(rilevante) : ''));
    barra.setAttribute('aria-expanded', 'false');
    barra.setAttribute('aria-controls', idScheda);
    return barra;
}

/** Una riga ha un solo punto di ingresso con Tab. Ogni pulsante identifica una data, anche senza campioni. */
export function andamento(componente, date, dati, adesso) {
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
        const campione = campioneDelGiorno(componente, giorno, giornoCampione);
        const { incidenti, manutenzioni } = eventiNelGiorno(dati, componente.id, giorno, adesso);
        const rilevante = durataRilevante(incidenti);
        const stato = statoDelGiorno(campione, incidenti, manutenzioni, rilevante);
        barre.append(barraGiorno(componente, giorno, stato, rilevante, giorno === date.at(-1), scheda.id));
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

/**
 * Gli intervalli di disservizio di un incidente, ciascuno con la sua gravità. Un episodio delle sonde riaperto dopo
 * un breve ripristino o aggravato ne ha più d'uno; senza `intervalli` (incidenti del team, archivi precedenti)
 * l'incidente dura da `iniziatoIl` a `risoltoIl` con il suo impatto. Un intervallo ancora aperto dura fino ad `adesso`.
 */
function intervalliIncidente(incidente, adesso) {
    const intervalli = incidente.intervalli?.length ? incidente.intervalli
        : [{ da: incidente.iniziatoIl, a: incidente.risoltoIl }];
    return intervalli.map(({ da, a, impatto }) => ({
        da, fine: a ? Date.parse(a) : adesso, impatto: impatto ?? incidente.impatto
    }));
}

/** Incidenti (con i tratti che cadono nel giorno) e manutenzioni dello stesso servizio o globali. */
function eventiNelGiorno(dati, idComponente, giorno, adesso) {
    const pertinente = evento => !evento.componenti?.length || evento.componenti.includes(idComponente);
    const incidenti = (dati?.incidenti ?? []).filter(pertinente).flatMap(incidente => {
        const tratti = intervalliIncidente(incidente, adesso).flatMap(({ da, fine, impatto }) => {
            const tratto = intervalloNelGiorno(da, fine, giorno);
            return tratto ? [{ ...tratto, impatto }] : [];
        });
        return tratti.length ? [{ incidente, tratti }] : [];
    });
    const manutenzioni = (dati?.manutenzioni ?? []).filter(intervento => {
        const fineEffettiva = intervento.ripristinataIl ?? intervento.fine;
        const fine = intervento.stato === 'IN_CORSO' && !fineEffettiva ? adesso : Date.parse(fineEffettiva);
        return pertinente(intervento) && intervalloNelGiorno(intervento.inizio, fine, giorno);
    });
    return { incidenti, manutenzioni };
}

/** La durata dell'unione dei tratti: un guasto riportato dal team e dalla sonda nello stesso orario conta una volta. */
function durataUnione(tratti) {
    let fineCoperta = -Infinity;
    let totale = 0;
    for (const { da, a } of [...tratti].sort((x, y) => x.da - y.da)) {
        totale += Math.max(0, a - Math.max(da, fineCoperta));
        fineCoperta = Math.max(a, fineCoperta);
    }
    return totale;
}

/**
 * Solo i tratti rilevanti e critici: niente minuti operativi fra una ricaduta e l'altra, né i minuti di rallentamento
 * di un episodio che poi si è aggravato.
 */
function durataRilevante(incidenti) {
    return durataUnione(incidenti.flatMap(({ tratti }) => tratti)
        .filter(({ impatto }) => ['RILEVANTE', 'CRITICO'].includes(impatto)));
}

function durata(ms) {
    if (ms < 60_000) return '< 1 min';
    const minuti = Math.floor(ms / 60_000);
    const ore = Math.floor(minuti / 60);
    return [ore && ore + ' h', minuti % 60 && minuti % 60 + ' min'].filter(Boolean).join(' ');
}

/**
 * Gli eventi pubblici dello stesso servizio (o globali) che interessano il giorno: titolo e dettaglio, prima gli
 * incidenti con la durata nel giorno, poi le manutenzioni. Un evento ancora aperto dura fino ad `adesso`.
 */
export function eventiDelGiorno(dati, componente, giorno, adesso) {
    const { incidenti, manutenzioni } = eventiNelGiorno(dati, componente.id, giorno, adesso);
    return [
        ...incidenti.map(({ incidente, tratti }) => ({ titolo: incidente.titolo, dettaglio: durata(durataUnione(tratti)) })),
        ...manutenzioni.map(intervento => ({ titolo: intervento.titolo, dettaglio: 'Manutenzione' }))
    ];
}

function navigazioneGiorni(barra) {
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
    return navigazione;
}

function contenutoGiorno(scheda, barra, giorno, componente, dati, adesso) {
    const data = el('time', giorno.testo);
    data.dateTime = giorno.chiave;
    const testata = el('div', null, 'data-giorno');
    testata.append(data, el('span', componente.nome));
    const stato = barra.dataset.stato;
    scheda.replaceChildren(testata, etichetta(statoDi(SERVIZIO, stato)));
    const rilevante = durataRilevante(eventiNelGiorno(dati, componente.id, giorno, adesso).incidenti);
    if (rilevante) scheda.append(el('p', 'Durata dei disservizi rilevanti e critici · ' + durata(rilevante)));
    const eventi = eventiDelGiorno(dati, componente, giorno, adesso);
    if (eventi.length) {
        const elenco = el('ul', null, 'eventi-giorno');
        elenco.append(...eventi.map(({ titolo, dettaglio }) => {
            const voce = el('li');
            voce.append(el('span', titolo), el('small', dettaglio));
            return voce;
        }));
        scheda.append(el('p', 'Eventi correlati', 'titolo-eventi'), elenco);
    } else if (stato === 'OPERATIVO') {
        scheda.append(el('p', 'Nessun problema segnalato in questo giorno.'));
    }
    scheda.append(navigazioneGiorni(barra));
}

export function chiudiGiorno(pagina) {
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

/** Giorno precedente o successivo dalla scheda aperta. */
function spostaGiorno(pagina, verso) {
    const attuale = pagina.giornoAperto.barra;
    const vicina = verso === 'precedente' ? attuale.previousElementSibling : attuale.nextElementSibling;
    if (!vicina) return;
    focalizzaBarra(vicina);
    apriGiorno(pagina, vicina);
    focalizzaComando(pagina, verso);
}

function alClic(pagina, evento) {
    const verso = evento.target.closest('[data-verso]')?.dataset.verso;
    if (verso && pagina.giornoAperto) {
        spostaGiorno(pagina, verso);
        return;
    }
    const barra = evento.target.closest('.giorno');
    if (!barra) return;
    focalizzaBarra(barra);
    if (pagina.giornoAperto?.barra === barra) chiudiGiorno(pagina);
    else apriGiorno(pagina, barra);
}

function allaTastiera(pagina, evento) {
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
}

/** Gli ascoltatori risiedono sul contenitore stabile, anche quando il monitor aggiorna tutti i campioni. */
export function collegaGiorni(pagina, documento) {
    pagina.servizi.addEventListener('click', evento => alClic(pagina, evento));
    pagina.servizi.addEventListener('keydown', evento => allaTastiera(pagina, evento));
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

/**
 * Dopo un ridisegno ritrova la barra che aveva il focus e quella con la scheda aperta (stesso servizio e giorno) e le
 * ripristina; se il focus era su un comando della scheda, torna sullo stesso comando.
 */
export function ripristinaSelezione(pagina, attivo, aperto) {
    if (!attivo?.dataset.giorno && !aperto) return;
    const barre = [...pagina.servizi.querySelectorAll('.giorno')];
    const ritrova = prima => barre.find(b => b.dataset.servizio === prima?.dataset.servizio
            && b.dataset.giorno === prima?.dataset.giorno);
    const focus = ritrova(attivo);
    if (focus) focalizzaBarra(focus);
    const selezionata = ritrova(aperto);
    if (!selezionata) return;
    if (attivo?.dataset.verso) focalizzaBarra(selezionata);
    apriGiorno(pagina, selezionata);
    focalizzaComando(pagina, attivo?.dataset.verso);
}
