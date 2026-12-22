import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { messaggioErrore, mostraAttesa, mostraEsito } from './esiti-form.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { ilGiorno } from './formato-data.js';
import { linkScarica } from './monitoraggio-dom.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { annullata, LetturaRecente } from './lettura-recente.js';
import { leggiPeriodi } from './periodo-monitoraggio.js';
import { registraErrore } from './registro-errori.js';
import {
    GRUPPI, descriviScheda, formattaEuro, formattaGiorno, formattaImporto, formattaNumero, mesiTrimestre,
    nomeTrimestre
} from './scheda-voci.js';

const TRIMESTRI = '/api/monitoraggio/trimestri';
const SCHEDE = '/api/monitoraggio/schede';
const RAPPORTI = Object.freeze({ INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' });
const TIPI = Object.freeze({
    operatori: { chiave: 'OPERATORE', etichetta: 'Operatori', nomi: ['operatore', 'operatori'],
        scheda: 'Scheda operatore', vuoto: 'Nessun operatore attivo in questo trimestre.', promemoria: 'SCHEDE',
        colonne: ['Operatore', 'Figure professionali', 'Ultimo invio', 'Stato'] },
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
 * Righe della tabella dei totali di un gruppo, nell'ordine del modello; dopo donne e uomini il totale dei destinatari,
 * sommato dal server. Una voce che manca vale zero.
 *
 * @param {(typeof GRUPPI)[number]} gruppo il gruppo della tabella
 * @returns {{tipo: 'voce'|'tot', etichetta: string, operatori: number, opt: number}[]}
 */
export function righeTotali({ operatori, opt }, { gruppo, voci }) {
    const valore = (somme, voce) => Number(somme?.voci?.[voce] ?? 0);
    const righe = voci.map(({ etichetta, voce }) =>
        ({ tipo: 'voce', etichetta, operatori: valore(operatori, voce), opt: valore(opt, voce) }));
    if (gruppo === 'destinatari') {
        const destinatari = somme => Number(somme?.destinatari ?? 0);
        righe.push({ tipo: 'tot', etichetta: 'Totale', operatori: destinatari(operatori), opt: destinatari(opt) });
    }
    return righe;
}

/**
 * Se schede ricevute e attese del tipo non sono ancora definitive. Con il monitoraggio su un servizio a parte la
 * completezza delle schede degli operatori si verifica dopo ({@code verificaCompletezza: 'IN_ATTESA'}); senza il campo,
 * e per le OPT, il conteggio è già definitivo.
 *
 * @param {{verificaCompletezza?: string} | null} riepilogo riepilogo del periodo
 * @param {'operatori'|'opt'} tipo
 */
export const conteggioInVerifica = (riepilogo, tipo) =>
    tipo === 'operatori' && riepilogo?.verificaCompletezza === 'IN_ATTESA';

/** Stato di un invio per la sua etichetta: da inviare, inviata o rettificata. */
export function statoInvio(invio) {
    if (!invio.schedaId) return { stato: 'manca', etichetta: 'Da inviare' };
    return invio.rettificataIl ? { stato: 'rett', etichetta: 'Rettificata' } : { stato: 'ok', etichetta: 'Inviata' };
}

/**
 * Le colonne di un invio dopo il nome: per gli operatori il rapporto con il Banco sotto il nome e le figure
 * professionali dichiarate, per le OPT il codice della struttura; poi il giorno dell'ultimo invio. Un dato che manca è vuoto. Due
 * account con lo stesso nome si distinguono dall'ID dell'account, sotto il nome.
 *
 * @returns {{sotto: string, dettaglio: string, giorno: string}}
 */
export function colonneInvio(invio, tipo) {
    const giorno = formattaGiorno(invio.rettificataIl ?? invio.inviataIl);
    const omonimo = invio.omonimo && invio.id ? 'ID account ' + invio.id : '';
    if (tipo === 'opt') return { sotto: omonimo, dettaglio: invio.riferimento ?? '', giorno };
    const sotto = [RAPPORTI[invio.riferimento], omonimo].filter(Boolean).join(' · ');
    return { sotto, dettaglio: (invio.figure ?? []).join(', '), giorno };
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

/** Ore e costo di ogni figura professionale, una voce ciascuna; il totale è già nel numero in alto. */
function vociFigure(figure) {
    return figure.map(({ nome, schede, ore, costo }) => {
        const voce = el('li');
        const testa = el('div', null, 'mon-figura-testa');
        testa.append(el('strong', nome),
            el('span', `${formattaNumero(schede)} ${schede === 1 ? 'scheda' : 'schede'}`, 'picus-meta'));
        const valori = el('p', null, 'mon-figura-valori');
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
        apriScheda.addEventListener('click', () => apri(invio, apriScheda));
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

/** Quando la scheda è stata inviata o rettificata, nel colore del suo stato. */
function chipScheda(invio) {
    const chip = el('p', invio.rettificataIl ? `Rettificata ${ilGiorno(formattaGiorno(invio.rettificataIl))}`
        : `Inviata ${ilGiorno(formattaGiorno(invio.inviataIl))}`, `chip chip-${statoInvio(invio).stato}`);
    chip.dataset.pannelloStato = '';
    return chip;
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

/** Numeri dei totali e dei conteggi quando il riepilogo del periodo non c'è ancora. */
const TRATTINO = '—';
/** Accanto a schede ricevute e attese quando il conteggio non è ancora definitivo. */
const IN_VERIFICA = 'In attesa di verifica';

/**
 * Il quadro del monitoraggio nella dashboard del Banco: periodo scelto, riepilogo, elenco degli invii e pannello delle
 * schede. Ogni lettura tiene un progressivo, così una risposta arrivata dopo un cambio di periodo non si mostra.
 */
class QuadroMonitoraggio {
    #documento;
    #radice;
    #richiesto;
    #creaPannello;
    #pannello = null;
    #anno;
    #esito;
    #trimestri;
    #segmenti;
    #promemoria;
    #avvisoAnni;
    #riprovaAnni;
    #elenco;
    #stato = {
        trimestre: null, anni: [], ultimo: null, primo: null, leggendoAnni: false,
        tipo: 'operatori', mancano: {}
    };
    /** Riepilogo del periodo e voci della scheda aperta: vale solo l'ultima lettura partita di ciascuno. */
    #letturaRiepilogo = new LetturaRecente();
    #letturaScheda = new LetturaRecente();

    constructor(documento, radice, { richiesto, creaPannello }) {
        this.#documento = documento;
        this.#radice = radice;
        this.#richiesto = richiesto;
        this.#creaPannello = creaPannello;
        this.#anno = documento.getElementById('monitoraggio-anno');
        this.#esito = documento.getElementById('monitoraggio-esito');
        this.#segmenti = [...radice.querySelectorAll('.segmenti [data-tipo]')];
        this.#trimestri = [...radice.querySelectorAll('.mon-trimestri [data-trimestre]')];
        this.#promemoria = this.#nodo('[data-promemoria]');
        this.#avvisoAnni = documento.getElementById('monitoraggio-anni-avviso');
        this.#riprovaAnni = this.#avvisoAnni.querySelector('[data-anni-riprova]');
        this.#elenco = this.#creaElenco();
        this.#collega();
    }

    /** Se i periodi del server sono già arrivati: prima non si legge nessun trimestre. */
    get pronto() {
        return Boolean(this.#stato.ultimo);
    }

    #nodo(selettore) {
        return this.#radice.querySelector(selettore);
    }

    #indirizzo(trimestre = this.#stato.trimestre) {
        return `${TRIMESTRI}/${trimestre.anno}/${trimestre.numero}`;
    }

    #creaElenco() {
        return new ElencoPaginato(this.#documento.getElementById('monitoraggio-invii'), {
            leggi: async (parametri, { automatica, signal } = {}) => {
                // Ogni riga resta del periodo e del tipo per cui è stata letta, anche se nel frattempo cambiano.
                const { tipo, trimestre } = this.#stato;
                parametri.set('tipo', tipo);
                const pagina = await api(`${this.#indirizzo(trimestre)}/invii?${parametri}`, { automatica, signal });
                return {
                    ...pagina,
                    righe: pagina.elementi.map(invio => rigaInvio(invio, tipo,
                        (scelto, origine) => this.#apriScheda(scelto, { tipo, trimestre }, origine)))
                };
            },
            cercaEtichetta: 'Cerca per nome',
            segnaposto: 'Nome o codice struttura',
            filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['inviate', 'Inviate'], ['mancanti', 'Da inviare']] }],
            colonne: TIPI.operatori.colonne,
            nomi: TIPI.operatori.nomi,
            vuoto: TIPI.operatori.vuoto
        });
    }

    #collega() {
        this.#anno.addEventListener('change', () => {
            const { trimestre, ultimo } = this.#stato;
            if (!trimestre) return;
            this.#vaiA(trimestreNellAnno(Number(this.#anno.value), trimestre.numero, ultimo));
        });
        for (const pulsante of this.#trimestri) {
            pulsante.addEventListener('click', () => {
                const numero = Number(pulsante.dataset.trimestre);
                const { trimestre } = this.#stato;
                if (!trimestre || pulsante.disabled || numero === trimestre.numero) return;
                this.#vaiA({ anno: trimestre.anno, numero });
            });
        }
        for (const segmento of this.#segmenti) segmento.addEventListener('click', () => this.#scegliTipo(segmento));
        this.#promemoria.addEventListener('click',
            () => apriPromemoria(this.#documento, this.#stato.tipo, this.#stato.trimestre));
        this.#riprovaAnni.addEventListener('click', () => void this.caricaPeriodi());
    }

    #vaiA(trimestre) {
        this.#stato.trimestre = trimestre;
        void this.carica();
    }

    /** Operatori o OPT: cambiano colonne, testi dell'elenco e promemoria, e l'elenco riparte dalla prima pagina. */
    #scegliTipo(segmento) {
        const tipo = segmento.dataset.tipo;
        if (this.#stato.tipo === tipo) return;
        this.#stato.tipo = tipo;
        for (const altro of this.#segmenti) altro.setAttribute('aria-pressed', String(altro === segmento));
        Object.assign(this.#elenco, { nomi: TIPI[tipo].nomi, testoVuoto: TIPI[tipo].vuoto });
        this.#elenco.colonne.replaceChildren(...TIPI[tipo].colonne.map(testo => el('span', testo)));
        this.#mostraPromemoria();
        if (this.#stato.trimestre) void this.#elenco.vaiA(0);
    }

    /** Anni nel menu e trimestri premibili per il trimestre mostrato: quelli non ancora conclusi restano spenti. */
    #mostraPeriodo() {
        const { ultimo, trimestre, anni } = this.#stato;
        this.#anno.replaceChildren(...anniProposti([...anni, trimestre.anno], ultimo).map(valore => {
            const voce = el('option', String(valore));
            voce.value = String(valore);
            return voce;
        }));
        this.#anno.value = String(trimestre.anno);
        for (const pulsante of this.#trimestri) {
            const numero = Number(pulsante.dataset.trimestre);
            pulsante.disabled = !trimestreConcluso({ anno: trimestre.anno, numero }, ultimo);
            pulsante.setAttribute('aria-pressed', String(numero === trimestre.numero));
        }
    }

    /**
     * I periodi del server: anni con schede, primo trimestre e ultimo concluso. Alla prima lettura riuscita si apre il
     * trimestre chiesto, se si può scegliere, altrimenti l'ultimo concluso. Se la lettura non riesce lo dice un avviso
     * con «Riprova», e si riprova anche riaprendo la sezione.
     */
    async caricaPeriodi() {
        if (this.#stato.leggendoAnni) return;
        this.#stato.leggendoAnni = true;
        this.#riprovaAnni.disabled = true;
        try {
            const { anni, primo, ultimo } = await leggiPeriodi();
            const primaLettura = !this.pronto;
            Object.assign(this.#stato, { anni, primo, ultimo });
            this.#avvisoAnni.hidden = true;
            if (primaLettura) {
                this.#vaiA(periodoAmmesso(this.#richiesto, ultimo, primo) ?? { anno: ultimo.anno, numero: ultimo.trimestre });
            } else this.#mostraPeriodo();
        } catch (causa) {
            registraErrore('Anni del monitoraggio non disponibili', causa);
            this.#avvisoAnni.hidden = false;
        } finally {
            this.#stato.leggendoAnni = false;
            this.#riprovaAnni.disabled = false;
        }
    }

    /**
     * Ore e costo per figura professionale. Chi ha lavorato in più figure conta in ognuna: quando succede, una nota
     * dice quante sono le schede in tutto, che sono quelle del numero in alto.
     */
    #mostraFigure(riepilogo) {
        const figure = riepilogo?.figure ?? [];
        this.#nodo('#monitoraggio-figure').replaceChildren(...vociFigure(figure));
        const nota = this.#nodo('#monitoraggio-figure-nota');
        if (!nota) return;
        const schede = riepilogo?.complessive?.schede ?? 0;
        const contate = figure.reduce((somma, figura) => somma + figura.schede, 0);
        nota.hidden = contate <= schede;
        nota.textContent = nota.hidden ? ''
            : `Chi ha lavorato in più figure conta una volta in ognuna: le schede in tutto sono ${formattaNumero(schede)}.`;
    }

    /** Totali, conteggi e promemoria: dal riepilogo del periodo, o trattini se il riepilogo non c'è. */
    #mostraRiepilogo(riepilogo = null) {
        this.#stato.mancano = {};
        for (const gruppo of GRUPPI) {
            const righe = righeTotali(riepilogo ?? {}, gruppo).map(riga => rigaTotali(riga, Boolean(riepilogo)));
            this.#nodo(`[data-totali="${gruppo.gruppo}"] tbody`).replaceChildren(...righe);
        }
        this.#mostraFigure(riepilogo);
        for (const tipo of Object.keys(TIPI)) {
            this.#mostraConteggio(tipo, riepilogo?.[tipo], conteggioInVerifica(riepilogo, tipo));
        }
        const costo = this.#nodo('[data-kpi="costo"]');
        if (!riepilogo) costo.replaceChildren(TRATTINO);
        else {
            const { ore, costo: euro } = riepilogo.complessive;
            costo.replaceChildren(formattaNumero(ore), ' ', el('small', 'ore'), ` · ${formattaImporto(euro)} `, el('small', '€'));
        }
        this.#mostraPromemoria();
    }

    /**
     * Schede ricevute e attese di operatori o OPT, nel numero in alto, nella barra e nel segmento. Un conteggio ancora
     * da verificare lo dice accanto al numero, così non si legge come definitivo.
     */
    #mostraConteggio(tipo, conteggio, inVerifica = false) {
        const { chiave, etichetta } = TIPI[tipo];
        const segmento = this.#radice.querySelector(`.segmenti [data-tipo="${tipo}"]`);
        const kpi = this.#nodo(`[data-kpi="${chiave}"]`);
        const barra = this.#nodo(`[data-avanz="${chiave}"]`);
        if (!conteggio) {
            kpi.replaceChildren(TRATTINO);
            barra.style.width = '0';
            segmento.textContent = etichetta;
            return;
        }
        const { ricevute, attese } = conteggio;
        this.#stato.mancano[tipo] = Math.max(0, attese - ricevute);
        const suAttese = `di ${formattaNumero(attese)}`;
        kpi.replaceChildren(formattaNumero(ricevute), ' ',
            el('small', inVerifica ? `${suAttese} · ${IN_VERIFICA}` : suAttese));
        barra.style.width = attese ? `${Math.min(100, (ricevute / attese) * 100)}%` : '0';
        segmento.textContent = `${etichetta} · ${formattaNumero(ricevute)} di ${formattaNumero(attese)}`;
    }

    /**
     * Il promemoria dice quanti mancano tra operatori o OPT nel periodo mostrato. Si invia solo se manca qualcuno e se
     * il riepilogo di quel periodo è arrivato.
     */
    #mostraPromemoria() {
        const mancano = this.#stato.mancano[this.#stato.tipo];
        const [uno, tanti] = TIPI[this.#stato.tipo].nomi;
        this.#promemoria.disabled = !mancano;
        this.#nodo('[data-promemoria-conta]').textContent = mancano === undefined ? '' : formattaNumero(mancano);
        if (mancano === undefined) {
            this.#promemoria.removeAttribute('aria-label');
            return;
        }
        this.#promemoria.setAttribute('aria-label',
            `Promemoria a chi manca: ${formattaNumero(mancano)} ${mancano === 1 ? uno : tanti}`);
    }

    /** Legge il riepilogo del periodo mostrato; una lettura partita dopo annulla questa e ne scarta la risposta. */
    async #leggiRiepilogo(opzioni) {
        const lettura = this.#letturaRiepilogo.avvia();
        try {
            const riepilogo = await api(this.#indirizzo(), { ...opzioni, signal: lettura.signal });
            if (!lettura.attuale()) return;
            this.#mostraRiepilogo(riepilogo);
            mostraEsito(this.#esito, '');
        } catch (causa) {
            if (!lettura.attuale() || annullata(causa)) return;
            // Una rilettura automatica non riuscita lascia i numeri di prima: li correggerà la prossima.
            if (opzioni?.automatica) throw causa;
            mostraEsito(this.#esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            this.#letturaRiepilogo.conclusa(lettura);
        }
    }

    /**
     * Rilegge il periodo mostrato senza svuotarlo: totali, conteggi e promemoria seguono le schede arrivate nel
     * frattempo, e l'elenco resta sulla pagina e sui filtri scelti. Con {@code automatica} è una rilettura che la
     * pagina fa da sola (#441): se non riesce l'errore torna a chi l'ha chiesta, senza messaggi.
     *
     * @param {{automatica?: boolean}} [occasione] quella degli aggiornamenti automatici
     */
    async aggiorna({ automatica = false } = {}) {
        if (!this.#stato.trimestre) return;
        if (automatica) {
            await Promise.all([this.#elenco.aggiorna({ automatica }),
                this.#leggiRiepilogo({ condividi: false, automatica })]);
            return;
        }
        const invii = this.#elenco.aggiorna()
            .catch(causa => registraErrore('Invii del monitoraggio non aggiornati', causa));
        await this.#leggiRiepilogo({ condividi: false });
        await invii;
    }

    /**
     * Mostra il periodo scelto da capo: appena cambia, nessun numero del precedente resta in pagina e il promemoria si
     * spegne finché non arriva il riepilogo. Se la lettura non riesce restano i trattini.
     */
    async carica() {
        const { trimestre } = this.#stato;
        this.#mostraPeriodo();
        this.#mostraRiepilogo();
        this.#documento.getElementById('monitoraggio-titolo').textContent = nomeTrimestre(trimestre);
        this.#nodo('[data-mon-mesi]').textContent = mesiTrimestre(trimestre);
        this.#nodo('[data-scarica-totali]').href = `${this.#indirizzo()}/totali.xlsx`;
        this.#nodo('[data-scarica-tutte]').href = `${this.#indirizzo()}/schede.zip`;
        mostraAttesa(this.#esito);
        const invii = this.#elenco.vaiA(0);
        await this.#leggiRiepilogo();
        await invii;
    }

    /** Il pannello laterale di una scheda: stato e download subito, le voci appena arrivano dal server. */
    async #apriScheda(invio, { tipo, trimestre }, origine) {
        const lettura = this.#letturaScheda.avvia();
        const scheda = `${SCHEDE}/${encodeURIComponent(invio.schedaId)}`;
        const voci = el('div', null, 'scheda-xl');
        voci.setAttribute('aria-live', 'polite');
        const attesa = el('p', null, 'picus-meta');
        mostraAttesa(attesa);
        voci.append(attesa);
        this.#pannello ??= this.#creaPannello();
        this.#pannello.apri({
            titolo: invio.nome, etichetta: `${TIPI[tipo].scheda} · ${nomeTrimestre(trimestre)}`, origine,
            corpo: [chipScheda(invio), voci],
            piede: [linkScarica(`${scheda}/excel`, null, { testo: 'Scarica Excel', classe: 'btn btn-primary' })]
        });
        try {
            const letta = await api(scheda, { signal: lettura.signal });
            if (lettura.attuale()) voci.replaceChildren(...descriviScheda(letta).map(bloccoScheda));
        } catch (causa) {
            if (!lettura.attuale() || annullata(causa)) return;
            const problema = el('p', messaggioErrore(causa), 'picus-esito picus-errore');
            problema.setAttribute('role', 'alert');
            voci.replaceChildren(problema);
        }
    }
}

/**
 * Monitoraggio del Banco: un trimestre scelto per anno e numero, con i totali di operatori e OPT, ore e costo per figura
 * professionale, chi ha inviato e chi no, il pannello di ogni scheda e i download in Excel. La prima lettura parte quando
 * la sezione si vede; quando si torna nella sezione il quadro si rilegge, perché nel frattempo possono essere arrivate
 * altre schede. Con la sezione in vista una scheda inviata o rettificata aggiorna il quadro da sola (#441).
 *
 * <p>I trimestri che si possono scegliere, dal primo all'ultimo concluso, li dà il server: finché non arrivano non si
 * legge nessun trimestre, e se la lettura non riesce lo dice un avviso con «Riprova».
 *
 * @param {Document} documento pagina della dashboard
 * @param {object} [opzioni]
 * @param {{anno: number, numero: number} | null} [opzioni.periodo] il trimestre da aprire, per esempio quello di una
 *     notifica; senza, quello dell'indirizzo o l'ultimo concluso
 * @param {() => PannelloLaterale} [opzioni.creaPannello] crea il pannello delle schede alla prima apertura
 * @param {typeof iscrivi} [opzioni.segui] iscrizione agli aggiornamenti automatici, sostituibile nei test
 */
export function initMonitoraggioBanco(documento = document, {
    periodo, creaPannello = () => new PannelloLaterale({ etichetta: 'Scheda', chiudi: 'Chiudi la scheda' }),
    segui = iscrivi
} = {}) {
    const radice = documento.getElementById('monitoraggio-banco');
    const sezione = documento.getElementById('rendicontazione');
    if (!radice || !sezione) return undefined;
    const richiesto = periodo === undefined ? periodoDellaPagina() : periodo;
    const quadro = new QuadroMonitoraggio(documento, radice, { richiesto, creaPannello });
    // Il quadro si legge la prima volta che la sezione si vede, appena arrivano i periodi, e si rilegge a ogni
    // ritorno; i periodi si rileggono alle riaperture finché non arrivano.
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello !== sezione) return;
        void (quadro.pronto ? quadro.aggiorna() : quadro.caricaPeriodi());
    }, { documento });
    // Nascosta non legge nulla: tornando nella sezione il quadro si rilegge comunque.
    segui('monitoraggio', ({ automatica } = {}) =>
        (quadro.pronto && !sezione.hidden ? quadro.aggiorna({ automatica }) : undefined));
    return { carica: () => quadro.carica(), aggiorna: () => quadro.aggiorna() };
}
