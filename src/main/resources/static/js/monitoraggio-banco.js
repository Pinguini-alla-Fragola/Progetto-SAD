import { api } from './area-client.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { linkScarica } from './monitoraggio-dom.js';
import { leggiPeriodi } from './periodo-monitoraggio.js';
import { registraErrore } from './registro-errori.js';
import {
    GRUPPI, TIPOLOGIE, descriviScheda, formattaEuro, formattaGiorno, formattaImporto, formattaNumero, mesiTrimestre,
    nomeTrimestre
} from './scheda-voci.js';

const TRIMESTRI = '/api/monitoraggio/trimestri';
const SCHEDE = '/api/monitoraggio/schede';
const RAPPORTI = Object.freeze({ INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' });
const TIPI = Object.freeze({
    operatori: { chiave: 'OPERATORE', etichetta: 'Operatori', nomi: ['operatore', 'operatori'],
        scheda: 'Scheda operatore', vuoto: 'Nessun operatore attivo in questo trimestre.', promemoria: 'SCHEDE',
        colonne: ['Operatore', 'Tipologia', 'Ultimo invio', 'Stato'] },
    opt: { chiave: 'OPT', etichetta: 'OPT', nomi: ['OPT', 'OPT'], scheda: 'Conteggi OPT',
        vuoto: 'Nessuna OPT attiva in questo trimestre.', promemoria: 'CONTEGGI',
        colonne: ['OPT', 'Codice struttura', 'Ultimo invio', 'Stato'] }
});

/**
 * Anni da proporre nel selettore, dal più recente: quelli con almeno una scheda e quello dell'ultimo trimestre
 * concluso, anche senza schede. Un anno senza trimestri conclusi non c'è.
 *
 * @param {number[]} anniConSchede anni letti dal server
 * @param {{anno: number, trimestre: number}} ultimo ultimo trimestre concluso
 */
export function anniProposti(anniConSchede, ultimo) {
    const anni = new Set((anniConSchede ?? []).filter(anno => Number.isInteger(anno) && anno <= ultimo.anno));
    anni.add(ultimo.anno);
    return [...anni].sort((primo, secondo) => secondo - primo);
}

/** Un trimestre si sceglie solo se è concluso. */
export const trimestreConcluso = ({ anno, numero }, ultimo) =>
    anno < ultimo.anno || (anno === ultimo.anno && numero <= ultimo.trimestre);

/**
 * Un trimestre chiesto da fuori, per esempio da una notifica, se si può scegliere: tra il primo ammesso e l'ultimo
 * concluso, entrambi dati dal server; altrimenti nessuno.
 *
 * @param {{anno: number, numero: number} | null} periodo trimestre chiesto
 * @param {{anno: number, trimestre: number}} ultimo ultimo trimestre concluso
 * @param {{anno: number, trimestre: number}} primo primo trimestre ammesso
 * @returns {{anno: number, numero: number} | null}
 */
export function periodoAmmesso(periodo, ultimo, primo) {
    if (!periodo) return null;
    const { anno, numero } = periodo;
    if (!Number.isInteger(anno) || ![1, 2, 3, 4].includes(numero)) return null;
    const dopoIlPrimo = anno > primo.anno || (anno === primo.anno && numero >= primo.trimestre);
    return dopoIlPrimo && trimestreConcluso({ anno, numero }, ultimo) ? { anno, numero } : null;
}

/** Il trimestre mostrato dopo aver cambiato anno: lo stesso numero se è concluso, altrimenti l'ultimo concluso. */
export function trimestreNellAnno(anno, numero, ultimo) {
    if (trimestreConcluso({ anno, numero }, ultimo)) return { anno, numero };
    return { anno: ultimo.anno, numero: ultimo.trimestre };
}

/**
 * Righe della tabella dei totali di un gruppo, nell'ordine del modello; dopo donne e uomini il totale dei destinatari.
 * Una voce che manca vale zero.
 *
 * @param {(typeof GRUPPI)[number]} gruppo il gruppo della tabella
 * @returns {{tipo: 'voce'|'tot', etichetta: string, operatori: number, opt: number}[]}
 */
export function righeTotali({ operatori, opt }, { gruppo, voci }) {
    const valore = (somme, voce) => Number(somme?.voci?.[voce] ?? 0);
    const righe = voci.map(({ etichetta, voce }) =>
        ({ tipo: 'voce', etichetta, operatori: valore(operatori, voce), opt: valore(opt, voce) }));
    if (gruppo === 'destinatari') {
        const destinatari = somme => valore(somme, 'DONNE') + valore(somme, 'UOMINI');
        righe.push({ tipo: 'tot', etichetta: 'Totale', operatori: destinatari(operatori), opt: destinatari(opt) });
    }
    return righe;
}

/** Stato di un invio per la sua etichetta: da inviare, inviata o rettificata. */
export function statoInvio(invio) {
    if (!invio.schedaId) return { stato: 'manca', etichetta: 'Da inviare' };
    return invio.rettificataIl ? { stato: 'rett', etichetta: 'Rettificata' } : { stato: 'ok', etichetta: 'Inviata' };
}

/**
 * Le colonne di un invio dopo il nome: per gli operatori il rapporto con il Banco sotto il nome e la tipologia
 * dichiarata, per le OPT il codice della struttura; poi il giorno dell'ultimo invio. Un dato che manca è vuoto. Due
 * account con lo stesso nome si distinguono dall'ID dell'account, sotto il nome.
 *
 * @returns {{sotto: string, dettaglio: string, giorno: string}}
 */
export function colonneInvio(invio, tipo) {
    const giorno = formattaGiorno(invio.rettificataIl ?? invio.inviataIl);
    const omonimo = invio.omonimo && invio.id ? 'ID account ' + invio.id : '';
    if (tipo === 'opt') return { sotto: omonimo, dettaglio: invio.riferimento ?? '', giorno };
    const sotto = [RAPPORTI[invio.riferimento], omonimo].filter(Boolean).join(' · ');
    return { sotto, dettaglio: TIPOLOGIE[invio.tipologia] ?? '', giorno };
}

/**
 * Il trimestre chiesto dall'indirizzo, per esempio da una notifica (`?anno=2025&trimestre=2`), così come è scritto: se
 * si può scegliere lo dice poi {@link periodoAmmesso}, quando arrivano i periodi del server.
 *
 * @param {string} ricerca parte dell'indirizzo dopo «?»
 * @returns {{anno: number, numero: number} | null}
 */
export function periodoDaIndirizzo(ricerca) {
    const parametri = new URLSearchParams(ricerca ?? '');
    if (!parametri.has('anno') || !parametri.has('trimestre')) return null;
    return { anno: Number(parametri.get('anno')), numero: Number(parametri.get('trimestre')) };
}

function cella(tag, testo, classe) {
    const nodo = el(tag, testo, classe);
    if (tag === 'th') nodo.scope = 'row';
    return nodo;
}

/** Una riga dei totali; senza riepilogo del periodo i numeri sono trattini. */
function rigaTotali(riga, conDati = true) {
    const tr = el('tr', null, riga.tipo === 'tot' ? 'tot' : null);
    const numero = valore => (conDati ? formattaNumero(valore) : '—');
    tr.append(cella('th', riga.etichetta), cella('td', numero(riga.operatori), 'n'), cella('td', numero(riga.opt), 'n'),
        cella('td', numero(riga.operatori + riga.opt), 'n forte'));
    return tr;
}

/** Ore e costo di ogni tipologia, una voce ciascuna; il totale è già nel numero in alto. */
function vociTipologie(tipologie) {
    return tipologie.map(({ tipologia, schede, ore, costo }) => {
        const voce = el('li');
        const testa = el('div', null, 'mon-tipologia-testa');
        testa.append(el('strong', TIPOLOGIE[tipologia] ?? tipologia),
            el('span', `${formattaNumero(schede)} ${schede === 1 ? 'scheda' : 'schede'}`, 'picus-meta'));
        const valori = el('p', null, 'mon-tipologia-valori');
        valori.append(el('span', `${formattaNumero(ore)} ore`), el('span', formattaEuro(costo)));
        voce.append(testa, valori);
        return voce;
    });
}

/** Una cella del dato: vuota mostra un trattino sul computer, mentre sul telefono si nasconde. */
function dato(testo, classe) {
    return testo ? el('span', testo, classe) : el('span', '—', `${classe} mon-vuoto`);
}

function rigaInvio(invio, tipo, apri) {
    const riga = el('article', null, 'mon-invio');
    const nome = el('div', null, 'mon-invio-nome');
    if (invio.schedaId) {
        const apriScheda = el('button', invio.nome, 'riga-apri');
        apriScheda.type = 'button';
        apriScheda.addEventListener('click', () => apri(invio));
        nome.append(apriScheda);
    } else nome.append(el('strong', invio.nome));
    const { sotto, dettaglio, giorno } = colonneInvio(invio, tipo);
    if (sotto) nome.append(el('span', sotto, 'picus-meta'));
    const dati = el('div', null, 'mon-invio-dati');
    dati.append(dato(dettaglio, 'mon-invio-dettaglio'), dato(giorno, 'mon-invio-giorno'));
    const { stato, etichetta } = statoInvio(invio);
    riga.append(nome, dati, el('span', etichetta, `chip chip-${stato}`), invio.schedaId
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
 * Il trimestre che l'indirizzo della pagina chiede, con `anno` e `trimestre` tolti subito dall'indirizzo: così un'altra
 * notifica, anche dello stesso trimestre, riapre la pagina invece di restare sul periodo scelto nel frattempo. Gli altri
 * parametri, come la `vista` di un'altra sezione, e il frammento restano.
 */
function periodoDellaPagina() {
    const posizione = globalThis.location;
    const parametri = new URLSearchParams(posizione?.search ?? '');
    if (!parametri.has('anno') && !parametri.has('trimestre')) return null;
    const periodo = periodoDaIndirizzo(posizione.search);
    parametri.delete('anno');
    parametri.delete('trimestre');
    const resto = parametri.toString();
    globalThis.history?.replaceState?.(globalThis.history.state, '',
        posizione.pathname + (resto ? `?${resto}` : '') + posizione.hash);
    return periodo;
}

/**
 * Monitoraggio del Banco: un trimestre scelto per anno e numero, con i totali di operatori e OPT, ore e costo per
 * tipologia, chi ha inviato e chi no, il pannello di ogni scheda e i download in Excel. La prima lettura parte quando
 * la sezione si vede; quando si torna nella sezione il quadro si rilegge, perché nel frattempo possono essere arrivate
 * altre schede.
 *
 * <p>I trimestri che si possono scegliere, dal primo all'ultimo concluso, li dà il server: finché non arrivano non si
 * legge nessun trimestre, e se la lettura non riesce lo dice un avviso con «Riprova».
 *
 * @param {Document} documento pagina della dashboard
 * @param {{periodo?: {anno: number, numero: number} | null}} opzioni il trimestre da aprire, per esempio quello di
 *     una notifica; senza, quello dell'indirizzo o l'ultimo concluso
 */
export function initMonitoraggioBanco(documento = document, { periodo } = {}) {
    const radice = documento.getElementById('monitoraggio-banco');
    const sezione = documento.getElementById('rendicontazione');
    if (!radice || !sezione) return undefined;
    const nodo = selettore => radice.querySelector(selettore);
    const anno = documento.getElementById('monitoraggio-anno');
    const esito = documento.getElementById('monitoraggio-esito');
    const pannello = documento.getElementById('monitoraggio-scheda');
    const segmenti = [...radice.querySelectorAll('.segmenti [data-tipo]')];
    const trimestri = [...radice.querySelectorAll('.mon-trimestri [data-trimestre]')];
    const promemoria = nodo('[data-promemoria]');
    const avvisoAnni = documento.getElementById('monitoraggio-anni-avviso');
    const riprovaAnni = avvisoAnni.querySelector('[data-anni-riprova]');
    const richiesto = periodo === undefined ? periodoDellaPagina() : periodo;
    const stato = {
        trimestre: null, anni: [], ultimo: null, primo: null, leggendoAnni: false,
        tipo: 'operatori', mancano: {}, mostrata: false, riepilogo: 0, scheda: 0
    };
    const indirizzo = (trimestre = stato.trimestre) => `${TRIMESTRI}/${trimestre.anno}/${trimestre.numero}`;

    const elenco = new ElencoPaginato(documento.getElementById('monitoraggio-invii'), {
        leggi: async parametri => {
            // Ogni riga resta del periodo e del tipo per cui è stata letta, anche se nel frattempo cambiano.
            const { tipo, trimestre } = stato;
            parametri.set('tipo', tipo);
            const pagina = await api(`${indirizzo(trimestre)}/invii?${parametri}`);
            return {
                ...pagina,
                righe: pagina.elementi.map(invio => rigaInvio(invio, tipo, () => apriScheda(invio, { tipo, trimestre })))
            };
        },
        cercaEtichetta: 'Cerca per nome',
        segnaposto: 'Nome o codice struttura',
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['inviate', 'Inviate'], ['mancanti', 'Da inviare']] }],
        colonne: TIPI.operatori.colonne,
        nomi: TIPI.operatori.nomi,
        vuoto: TIPI.operatori.vuoto
    });

    /** Anni nel menu e trimestri premibili per il trimestre mostrato: quelli non ancora conclusi restano spenti. */
    function mostraPeriodo() {
        const { ultimo } = stato;
        anno.replaceChildren(...anniProposti([...stato.anni, stato.trimestre.anno], ultimo).map(valore => {
            const voce = el('option', String(valore));
            voce.value = String(valore);
            return voce;
        }));
        anno.value = String(stato.trimestre.anno);
        for (const pulsante of trimestri) {
            const numero = Number(pulsante.dataset.trimestre);
            pulsante.disabled = !trimestreConcluso({ anno: stato.trimestre.anno, numero }, ultimo);
            pulsante.setAttribute('aria-pressed', String(numero === stato.trimestre.numero));
        }
    }

    /**
     * I periodi del server: anni con schede, primo trimestre e ultimo concluso. Alla prima lettura riuscita si apre il
     * trimestre chiesto, se si può scegliere, altrimenti l'ultimo concluso. Se la lettura non riesce lo dice un avviso
     * con «Riprova», e si riprova anche riaprendo la sezione.
     */
    async function caricaPeriodi() {
        if (stato.leggendoAnni) return;
        stato.leggendoAnni = true;
        riprovaAnni.disabled = true;
        try {
            const { anni, primo, ultimo } = await leggiPeriodi();
            const primaLettura = !stato.ultimo;
            Object.assign(stato, { anni, primo, ultimo });
            avvisoAnni.hidden = true;
            if (primaLettura) {
                stato.trimestre = periodoAmmesso(richiesto, ultimo, primo) ?? { anno: ultimo.anno, numero: ultimo.trimestre };
                void carica();
            } else mostraPeriodo();
        } catch (causa) {
            registraErrore('Anni del monitoraggio non disponibili', causa);
            avvisoAnni.hidden = false;
        } finally {
            stato.leggendoAnni = false;
            riprovaAnni.disabled = false;
        }
    }

    /**
     * Appena cambia il periodo nessun numero del precedente resta in pagina: totali e conteggi tornano trattini e il
     * promemoria si spegne finché non arriva il riepilogo del periodo scelto. Se la lettura non riesce restano così.
     */
    function svuotaRiepilogo() {
        stato.mancano = {};
        for (const gruppo of GRUPPI) {
            const righe = righeTotali({}, gruppo).map(riga => rigaTotali(riga, false));
            nodo(`[data-totali="${gruppo.gruppo}"] tbody`).replaceChildren(...righe);
        }
        nodo('#monitoraggio-tipologie').replaceChildren();
        for (const [tipo, { chiave, etichetta }] of Object.entries(TIPI)) {
            nodo(`[data-kpi="${chiave}"]`).replaceChildren('—');
            nodo(`[data-avanz="${chiave}"]`).style.width = '0';
            radice.querySelector(`.segmenti [data-tipo="${tipo}"]`).textContent = etichetta;
        }
        nodo('[data-kpi="costo"]').replaceChildren('—');
        mostraPromemoria();
    }

    function mostraRiepilogo(riepilogo) {
        for (const gruppo of GRUPPI) {
            const righe = righeTotali(riepilogo, gruppo).map(riga => rigaTotali(riga));
            nodo(`[data-totali="${gruppo.gruppo}"] tbody`).replaceChildren(...righe);
        }
        nodo('#monitoraggio-tipologie').replaceChildren(...vociTipologie(riepilogo.tipologie));
        for (const [tipo, { chiave, etichetta }] of Object.entries(TIPI)) {
            const { ricevute, attese } = riepilogo[tipo];
            stato.mancano[tipo] = Math.max(0, attese - ricevute);
            nodo(`[data-kpi="${chiave}"]`)
                .replaceChildren(formattaNumero(ricevute), ' ', el('small', `di ${formattaNumero(attese)}`));
            nodo(`[data-avanz="${chiave}"]`).style.width = attese ? `${Math.min(100, (ricevute / attese) * 100)}%` : '0';
            radice.querySelector(`.segmenti [data-tipo="${tipo}"]`).textContent =
                `${etichetta} · ${formattaNumero(ricevute)} di ${formattaNumero(attese)}`;
        }
        const ore = riepilogo.tipologie.reduce((totale, riga) => totale + Number(riga.ore ?? 0), 0);
        const costo = riepilogo.tipologie.reduce((totale, riga) => totale + Number(riga.costo ?? 0), 0);
        nodo('[data-kpi="costo"]').replaceChildren(formattaNumero(ore), ' ', el('small', 'ore'),
            ` · ${formattaImporto(costo)} `, el('small', '€'));
        mostraPromemoria();
    }

    /**
     * Il promemoria dice quanti mancano tra operatori o OPT nel periodo mostrato. Si invia solo se manca qualcuno e se
     * il riepilogo di quel periodo è arrivato.
     */
    function mostraPromemoria() {
        const mancano = stato.mancano[stato.tipo];
        const [uno, tanti] = TIPI[stato.tipo].nomi;
        promemoria.disabled = !mancano;
        nodo('[data-promemoria-conta]').textContent = mancano === undefined ? '' : formattaNumero(mancano);
        if (mancano === undefined) {
            promemoria.removeAttribute('aria-label');
            return;
        }
        promemoria.setAttribute('aria-label',
            `Promemoria a chi manca: ${formattaNumero(mancano)} ${mancano === 1 ? uno : tanti}`);
    }

    /**
     * Rilegge il periodo mostrato senza svuotarlo: totali, conteggi e promemoria seguono le schede arrivate nel
     * frattempo, e l'elenco resta sulla pagina e sui filtri scelti.
     */
    async function aggiorna() {
        if (!stato.trimestre) return;
        const richiesta = ++stato.riepilogo;
        const invii = elenco.aggiorna().catch(causa => registraErrore('Invii del monitoraggio non aggiornati', causa));
        try {
            const riepilogo = await api(indirizzo(), { condividi: false });
            if (richiesta !== stato.riepilogo) return;
            mostraRiepilogo(riepilogo);
            mostraEsito(esito, '');
        } catch (causa) {
            if (richiesta !== stato.riepilogo) return;
            mostraEsito(esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        }
        await invii;
    }

    async function carica() {
        const richiesta = ++stato.riepilogo;
        const { trimestre } = stato;
        mostraPeriodo();
        svuotaRiepilogo();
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

    async function apriScheda(invio, { tipo, trimestre }) {
        const richiesta = ++stato.scheda;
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
    anno.addEventListener('change', () => {
        if (!stato.trimestre) return;
        stato.trimestre = trimestreNellAnno(Number(anno.value), stato.trimestre.numero, stato.ultimo);
        void carica();
    });
    for (const pulsante of trimestri) {
        pulsante.addEventListener('click', () => {
            const numero = Number(pulsante.dataset.trimestre);
            if (!stato.trimestre || pulsante.disabled || numero === stato.trimestre.numero) return;
            stato.trimestre = { anno: stato.trimestre.anno, numero };
            void carica();
        });
    }
    for (const segmento of segmenti) {
        segmento.addEventListener('click', () => {
            if (stato.tipo === segmento.dataset.tipo) return;
            stato.tipo = segmento.dataset.tipo;
            for (const altro of segmenti) altro.setAttribute('aria-pressed', String(altro === segmento));
            Object.assign(elenco, { nomi: TIPI[stato.tipo].nomi, testoVuoto: TIPI[stato.tipo].vuoto });
            elenco.colonne.replaceChildren(...TIPI[stato.tipo].colonne.map(testo => el('span', testo)));
            mostraPromemoria();
            if (stato.trimestre) void elenco.vaiA(0);
        });
    }
    promemoria.addEventListener('click', () => apriPromemoria(documento, stato.tipo, stato.trimestre));
    riprovaAnni.addEventListener('click', () => void caricaPeriodi());

    // Il quadro si legge la prima volta che la sezione si vede, appena arrivano i periodi, e si rilegge a ogni
    // ritorno; i periodi si rileggono alle riaperture finché non arrivano.
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello !== sezione) return;
        stato.mostrata = true;
        if (!stato.ultimo) {
            void caricaPeriodi();
            return;
        }
        void aggiorna();
    }, { documento });
    return { carica, aggiorna };
}
