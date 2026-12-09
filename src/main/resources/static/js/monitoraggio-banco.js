import { api } from './area-client.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { linkScarica } from './monitoraggio-dom.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';
import {
    GRUPPI, TIPOLOGIE, chiaveTrimestre, descriviScheda, formattaEuro, formattaGiorno, formattaImporto, formattaNumero,
    leggiChiaveTrimestre, mesiTrimestre, nomeTrimestre, opzioneTrimestre, trimestriConclusi
} from './scheda-voci.js';

const TRIMESTRI = '/api/monitoraggio/trimestri';
const SCHEDE = '/api/monitoraggio/schede';
const RAPPORTI = Object.freeze({ INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' });
const TIPI = Object.freeze({
    operatori: { chiave: 'OPERATORE', nomi: ['operatore', 'operatori'], scheda: 'Scheda operatore',
        vuoto: 'Nessun operatore attivo in questo trimestre.', promemoria: 'SCHEDE' },
    opt: { chiave: 'OPT', nomi: ['OPT', 'OPT'], scheda: 'Conteggi OPT',
        vuoto: 'Nessuna OPT attiva in questo trimestre.', promemoria: 'CONTEGGI' }
});
const PRIMO_ANNO_MONITORAGGIO = 2020;

/**
 * Righe della tabella dei totali, nell'ordine del modello: un titolo per gruppo, poi le voci; dopo donne e uomini il
 * totale dei destinatari.
 *
 * @returns {({tipo: 'gruppo', titolo: string}|{tipo: 'voce'|'tot', etichetta: string, operatori: number, opt: number})[]}
 */
export function righeTotali({ operatori, opt }) {
    const righe = [];
    const valore = (somme, voce) => Number(somme?.voci?.[voce] ?? 0);
    for (const { gruppo, titolo, voci } of GRUPPI) {
        righe.push({ tipo: 'gruppo', titolo });
        for (const { etichetta, voce } of voci) {
            righe.push({ tipo: 'voce', etichetta, operatori: valore(operatori, voce), opt: valore(opt, voce) });
        }
        if (gruppo === 'destinatari') {
            righe.push({ tipo: 'tot', etichetta: 'Totale', operatori: valore(operatori, 'DONNE') + valore(operatori, 'UOMINI'),
                opt: valore(opt, 'DONNE') + valore(opt, 'UOMINI') });
        }
    }
    return righe;
}

/** Stato di un invio per la sua etichetta: da inviare, inviata o rettificata. */
export function statoInvio(invio) {
    if (!invio.schedaId) return { stato: 'manca', etichetta: 'Da inviare' };
    return invio.rettificataIl ? { stato: 'rett', etichetta: 'Rettificata' } : { stato: 'ok', etichetta: 'Inviata' };
}

/**
 * La riga sotto il nome: per le OPT il codice della struttura, per gli operatori la tipologia dichiarata o, prima
 * dell'invio e tra omonimi, il rapporto con il Banco; poi il giorno dell'ultimo invio.
 */
export function sottotitoloInvio(invio, tipo) {
    const parti = [];
    if (tipo === 'opt') parti.push(invio.riferimento);
    else {
        if (invio.tipologia) parti.push(TIPOLOGIE[invio.tipologia]);
        if (!invio.tipologia || invio.omonimo) parti.push(RAPPORTI[invio.riferimento]);
    }
    parti.push(formattaGiorno(invio.rettificataIl ?? invio.inviataIl));
    return parti.filter(Boolean).join(' · ');
}

function cella(tag, testo, classe) {
    const nodo = el(tag, testo, classe);
    if (tag === 'th') nodo.scope = 'row';
    return nodo;
}

function rigaTotali(riga) {
    const tr = el('tr', null, riga.tipo === 'voce' ? null : riga.tipo);
    if (riga.tipo === 'gruppo') {
        const titolo = el('th', riga.titolo);
        titolo.colSpan = 4;
        titolo.scope = 'colgroup';
        tr.append(titolo);
        return tr;
    }
    tr.append(cella('th', riga.etichetta), cella('td', formattaNumero(riga.operatori), 'n'),
        cella('td', formattaNumero(riga.opt), 'n'), cella('td', formattaNumero(riga.operatori + riga.opt), 'n forte'));
    return tr;
}

function righeTipologie(tipologie) {
    const righe = tipologie.map(({ tipologia, schede, ore, costo }) => {
        const tr = el('tr');
        const nome = cella('th', TIPOLOGIE[tipologia] ?? tipologia);
        nome.append(el('span', `${formattaNumero(schede)} ${schede === 1 ? 'scheda' : 'schede'}`, 'picus-meta'));
        tr.append(nome, cella('td', formattaNumero(ore), 'n'), cella('td', formattaEuro(costo), 'n'));
        return tr;
    });
    const somma = campo => tipologie.reduce((totale, riga) => totale + Number(riga[campo] ?? 0), 0);
    const totale = el('tr', null, 'tot');
    totale.append(cella('th', 'Totale'), cella('td', formattaNumero(somma('ore')), 'n'),
        cella('td', formattaEuro(somma('costo')), 'n'));
    return [...righe, totale];
}

function rigaInvio(invio, tipo, apri) {
    const riga = el('article', null, 'mon-invio');
    const testo = el('div');
    if (invio.schedaId) {
        const nome = el('button', invio.nome, 'riga-apri');
        nome.type = 'button';
        nome.addEventListener('click', () => apri(invio));
        testo.append(nome);
    } else testo.append(el('strong', invio.nome));
    testo.append(el('span', sottotitoloInvio(invio, tipo), 'picus-meta'));
    const { stato, etichetta } = statoInvio(invio);
    riga.append(testo, el('span', etichetta, `chip chip-${stato}`), invio.schedaId
        ? linkScarica(`${SCHEDE}/${encodeURIComponent(invio.schedaId)}/excel`, `Scarica in Excel la scheda di ${invio.nome}`)
        : el('span', null, 'mon-invio-vuoto'));
    return riga;
}

function bloccoScheda({ titolo, voci }) {
    const box = el('div');
    const elenco = el('dl');
    for (const [termine, valore] of voci) elenco.append(el('dt', termine), el('dd', valore));
    box.append(el('h3', titolo), elenco);
    return box;
}

/** Apre il promemoria delle Comunicazioni sul trimestre mostrato: chi non ha inviato è già scelto. */
function apriPromemoria(documento, tipo, trimestre) {
    documento.querySelector('.area-nav a[href="#comunicazioni"]')?.click();
    documento.getElementById('comunicazioni-tab-promemoria')?.click();
    const form = documento.getElementById('comunicazione-promemoria');
    if (!form || !trimestre) return;
    const imposta = (nome, valore, ...eventi) => {
        const campo = form.elements.namedItem(nome);
        if (!campo) return;
        campo.value = valore;
        for (const evento of eventi) campo.dispatchEvent(new Event(evento, { bubbles: true }));
    };
    imposta('datiRichiesti', TIPI[tipo].promemoria, 'change');
    imposta('anno', String(trimestre.anno), 'input', 'change');
    imposta('trimestre', String(trimestre.numero), 'input', 'change');
}

/**
 * Monitoraggio del Banco: un trimestre con i totali di operatori e OPT, ore e costo per tipologia, chi ha inviato e
 * chi no, il pannello di ogni scheda e i download in Excel. La prima lettura parte quando la sezione si vede.
 */
export function initMonitoraggioBanco(documento = document) {
    const radice = documento.getElementById('monitoraggio-banco');
    const sezione = documento.getElementById('rendicontazione');
    if (!radice || !sezione) return undefined;
    const nodo = selettore => radice.querySelector(selettore);
    const periodo = documento.getElementById('monitoraggio-periodo');
    const esito = documento.getElementById('monitoraggio-esito');
    const pannello = documento.getElementById('monitoraggio-scheda');
    const segmenti = [...radice.querySelectorAll('.segmenti [data-tipo]')];
    const stato = { trimestre: null, tipo: 'operatori', riepilogo: 0, scheda: 0 };
    const indirizzo = () => `${TRIMESTRI}/${stato.trimestre.anno}/${stato.trimestre.numero}`;

    const ultimo = ultimoTrimestreConcluso();
    const quanti = (ultimo.anno - PRIMO_ANNO_MONITORAGGIO) * 4 + ultimo.trimestre;
    periodo.replaceChildren(...trimestriConclusi(ultimo, quanti).map(trimestre => {
        const voce = el('option', opzioneTrimestre(trimestre));
        voce.value = chiaveTrimestre(trimestre);
        return voce;
    }));

    const elenco = new ElencoPaginato(documento.getElementById('monitoraggio-invii'), {
        leggi: async parametri => {
            parametri.set('tipo', stato.tipo);
            const tipo = stato.tipo;
            const pagina = await api(`${indirizzo()}/invii?${parametri}`);
            return { ...pagina, righe: pagina.elementi.map(invio => rigaInvio(invio, tipo, apriScheda)) };
        },
        cercaEtichetta: 'Cerca per nome',
        segnaposto: 'Nome o codice struttura',
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['inviate', 'Inviate'], ['mancanti', 'Da inviare']] }],
        nomi: TIPI.operatori.nomi,
        vuoto: TIPI.operatori.vuoto
    });

    function mostraRiepilogo(riepilogo) {
        nodo('#monitoraggio-totali tbody').replaceChildren(...righeTotali(riepilogo).map(rigaTotali));
        nodo('#monitoraggio-tipologie tbody').replaceChildren(...righeTipologie(riepilogo.tipologie));
        for (const [tipo, { chiave }] of Object.entries(TIPI)) {
            const { ricevute, attese } = riepilogo[tipo];
            nodo(`[data-kpi="${chiave}"]`)
                .replaceChildren(formattaNumero(ricevute), ' ', el('small', `di ${formattaNumero(attese)}`));
            nodo(`[data-avanz="${chiave}"]`).style.width = attese ? `${Math.min(100, (ricevute / attese) * 100)}%` : '0';
            radice.querySelector(`.segmenti [data-tipo="${tipo}"]`).textContent =
                `${tipo === 'opt' ? 'OPT' : 'Operatori'} · ${formattaNumero(ricevute)} di ${formattaNumero(attese)}`;
        }
        const ore = riepilogo.tipologie.reduce((totale, riga) => totale + Number(riga.ore ?? 0), 0);
        const costo = riepilogo.tipologie.reduce((totale, riga) => totale + Number(riga.costo ?? 0), 0);
        nodo('[data-kpi="costo"]').replaceChildren(formattaNumero(ore), ' ', el('small', 'ore'),
            ` · ${formattaImporto(costo)} `, el('small', '€'));
    }

    async function carica() {
        const richiesta = ++stato.riepilogo;
        const { trimestre } = stato;
        documento.getElementById('monitoraggio-titolo').textContent = nomeTrimestre(trimestre);
        nodo('[data-mon-mesi]').textContent = mesiTrimestre(trimestre);
        nodo('[data-scarica-totali]').href = `${indirizzo()}/totali.xlsx`;
        nodo('[data-scarica-tutte]').href = `${indirizzo()}/schede.zip`;
        mostraEsito(esito, 'Caricamento in corso…');
        const invii = elenco.vaiA(0);
        try {
            const riepilogo = await api(indirizzo());
            if (richiesta !== stato.riepilogo) return;
            mostraRiepilogo(riepilogo);
            mostraEsito(esito, '');
        } catch (causa) {
            if (richiesta !== stato.riepilogo) return;
            mostraEsito(esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        }
        await invii;
    }

    async function apriScheda(invio) {
        const richiesta = ++stato.scheda;
        const { tipo, trimestre } = stato;
        const corpo = pannello.querySelector('[data-pannello-corpo]');
        const { stato: tono } = statoInvio(invio);
        pannello.querySelector('#monitoraggio-scheda-nome').textContent = invio.nome;
        pannello.querySelector('[data-pannello-tipo]').textContent = `${TIPI[tipo].scheda} · ${nomeTrimestre(trimestre)}`;
        const quando = pannello.querySelector('[data-pannello-stato]');
        quando.className = `chip chip-${tono}`;
        quando.textContent = invio.rettificataIl ? `Rettificata il ${formattaGiorno(invio.rettificataIl)}`
            : `Inviata il ${formattaGiorno(invio.inviataIl)}`;
        pannello.querySelector('[data-pannello-scarica]').href = `${SCHEDE}/${encodeURIComponent(invio.schedaId)}/excel`;
        corpo.replaceChildren(el('p', 'Caricamento in corso…', 'picus-meta'));
        if (!pannello.open) pannello.showModal();
        try {
            const scheda = await api(`${SCHEDE}/${encodeURIComponent(invio.schedaId)}`);
            if (richiesta === stato.scheda) corpo.replaceChildren(...descriviScheda(scheda).map(bloccoScheda));
        } catch (causa) {
            if (richiesta !== stato.scheda) return;
            const problema = el('p', messaggioErrore(causa), 'picus-errore');
            problema.setAttribute('role', 'alert');
            corpo.replaceChildren(problema);
        }
    }

    // Il pannello si chiude anche toccando lo sfondo: un clic fuori dal suo riquadro arriva al dialog stesso.
    pannello.addEventListener('click', evento => {
        if (evento.target !== pannello) return;
        const r = pannello.getBoundingClientRect();
        const dentro = evento.clientX >= r.left && evento.clientX <= r.right
            && evento.clientY >= r.top && evento.clientY <= r.bottom;
        if (!dentro) pannello.close();
    });
    periodo.addEventListener('change', () => {
        stato.trimestre = leggiChiaveTrimestre(periodo.value);
        if (stato.trimestre) void carica();
    });
    for (const segmento of segmenti) {
        segmento.addEventListener('click', () => {
            if (stato.tipo === segmento.dataset.tipo) return;
            stato.tipo = segmento.dataset.tipo;
            for (const altro of segmenti) altro.setAttribute('aria-pressed', String(altro === segmento));
            Object.assign(elenco, { nomi: TIPI[stato.tipo].nomi, testoVuoto: TIPI[stato.tipo].vuoto });
            void elenco.vaiA(0);
        });
    }
    nodo('[data-promemoria]').addEventListener('click', evento => {
        evento.preventDefault();
        apriPromemoria(documento, stato.tipo, stato.trimestre);
    });

    const unaVolta = new AbortController();
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello !== sezione) return;
        unaVolta.abort();
        stato.trimestre = leggiChiaveTrimestre(periodo.value);
        void carica();
    }, { signal: unaVolta.signal, documento });
    return { carica };
}
