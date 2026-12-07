import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { leggiRubrica, leggiRubricaAccount } from './rubrica-banco.js';
import { leggiElenco } from './catalogo-condiviso.js';
import { el } from './dom.js';
import { creaCellaTesto, creaTabellaMisure, raggruppaPerOpt, raggruppaTotaliPerMisura } from './conteggi-tabelle.js';
import { risolviEtichettePeriodo } from './conteggi-categorie.js';
import { CatalogoConteggi } from './conteggi-catalogo.js';
import { registraErrore, ripiega } from './registro-errori.js';
import { BarraCorrezioneConteggi } from './conteggi-opt-rettifica.js';

const VUOTO = 'Nessun conteggio registrato per il periodo selezionato.';

export function aggiungiFinePeriodo(params, annoFine, trimestreFine, annoInizio, trimestreInizio) {
    if (Boolean(annoFine) !== Boolean(trimestreFine)) {
        throw new Error("Indica sia l'anno sia il trimestre finale.");
    }
    if (annoFine) {
        if (annoInizio !== undefined && trimestreInizio !== undefined) {
            const aInizio = Number(annoInizio);
            const tInizio = Number(trimestreInizio);
            const aFine = Number(annoFine);
            const tFine = Number(trimestreFine);
            if (aFine < aInizio || (aFine === aInizio && tFine < tInizio)) {
                throw new Error('Il periodo finale non può precedere quello iniziale.');
            }
        }
        params.set('annoFine', annoFine);
        params.set('trimestreFine', trimestreFine);
    }
}

function descriviPeriodo({ anno, trimestre, annoFine, trimestreFine }) {
    if (annoFine && trimestreFine) {
        return `Totale dal ${trimestre}º trimestre ${anno} al ${trimestreFine}º trimestre ${annoFine}`;
    }
    return `${trimestre}º trimestre ${anno}`;
}

/** Criterio della #176: i valori sono dichiarati e le categorie sovrapponibili non indicano persone uniche. */
function notaConteggi(periodo, { catalogoNonAggiornato, misureNonRisolte = [] }) {
    let nota = `${descriviPeriodo(periodo)} · Conteggi dichiarati: le categorie sovrapponibili restano distinte \
(non indicano persone uniche). Una persona può rientrare in più voci; lo 0 è un valore dichiarato, le voci non dichiarate \
sono assenti.`;
    if (catalogoNonAggiornato || misureNonRisolte.length > 0) {
        const elenco = misureNonRisolte.length ? ` (${misureNonRisolte.map(id => `#${id}`).join(', ')})` : '';
        nota += ` Avviso: alcuni nomi misura non sono stati aggiornati per un errore temporaneo${elenco}; riprova la consultazione per aggiornare.`;
    }
    return nota;
}

/**
 * Consultazione dei conteggi per periodo: la OPT vede i propri, il Banco quelli di tutte le OPT con i totali.
 * Ogni consultazione ha un progressivo: le risposte di una consultazione superata si ignorano.
 */
class ConsultazioneConteggi {
    constructor(catalogo, { form, lista, esito, riprova, mostraOpt, utenteId = '', rubrica = new Map(), correzione = null }) {
        Object.assign(this, { catalogo, form, lista, esito, riprova, mostraOpt, utenteId, rubrica, correzione });
        this.submit = form.querySelector?.('button[type="submit"]');
        this.progressivo = 0;
        this.ultimoPeriodo = undefined;
        this.filtroInModifica = false;
    }

    avvertenza() {
        return document.getElementById(this.mostraOpt ? 'riepilogo-opt-avvertenza' : 'conteggi-avvertenza');
    }

    formattaOpt(optId) {
        const chiave = String(optId ?? '');
        const op = this.rubrica.get(chiave);
        if (!op) return { principale: `OPT (${chiave})`, dettaglio: '' };
        const partiDettaglio = [];
        if (op.riferimento && (op.omonimo || op.stato === 'REVOCATO')) partiDettaglio.push(op.riferimento);
        if (op.stato === 'REVOCATO') partiDettaglio.push('Account revocato');
        if (op.omonimo) partiDettaglio.push(`ID ${op.id}`);
        return { principale: op.nome || `OPT (${chiave})`, dettaglio: partiDettaglio.join(' · ') };
    }

    tabellaMisure(misure, etichetta, colonnaValore, classeMisura, etichettePeriodo) {
        return creaTabellaMisure(misure, {
            etichetta, colonnaValore, classeMisura,
            nomeMisura: id => this.catalogo.nome(id),
            nomeVoce: codice => etichettePeriodo?.get(codice) || codice
        });
    }

    /** Un riquadro per organizzazione. */
    gruppiOpt(dati, etichettePeriodo) {
        return [...raggruppaPerOpt(dati)].map(([optId, misure]) => {
            const { principale, dettaglio } = this.formattaOpt(optId);
            const gruppo = el('article', null, 'conteggi-gruppo');
            const testata = el('header');
            testata.append(el('h3', principale));
            if (dettaglio) testata.append(el('p', dettaglio, 'picus-meta'));
            gruppo.append(testata, this.tabellaMisure(misure, 'Conteggi di ' + principale, 'Conteggio dichiarato', undefined, etichettePeriodo));
            return listRow(gruppo, { filters: { misura: [...misure.keys()].map(id => this.catalogo.nome(id)) } });
        });
    }

    righeProprie(dati, etichettePeriodo) {
        return (dati || []).map(({ conteggio: c }) => {
            const art = el('article', null, 'account-row');
            art.append(
                creaCellaTesto('Misura', this.catalogo.nome(c.misuraId), true),
                creaCellaTesto('Voce', etichettePeriodo?.get(c.voce) || c.voce, false),
                creaCellaTesto('Conteggio dichiarato', String(c.valore ?? ''), true)
            );
            return art;
        });
    }

    /** Mostra i totali tra le OPT così come li calcola il server, dalla stessa lettura delle righe. */
    mostraTotali(totali, etichettePeriodo = null) {
        const contenitore = document.getElementById('riepilogo-opt-totali');
        if (!contenitore) return;
        const misure = raggruppaTotaliPerMisura(totali);
        if (misure.size === 0) {
            contenitore.replaceChildren(el('p', VUOTO, 'picus-empty'));
        } else {
            const ordinate = [...misure].sort(([a], [b]) => this.catalogo.nome(a).localeCompare(this.catalogo.nome(b), 'it'));
            const riquadro = el('div', null, 'conteggi-gruppo');
            riquadro.append(this.tabellaMisure(ordinate, 'Totali per misura e voce', 'Totale', 'totali-misura', etichettePeriodo));
            contenitore.replaceChildren(riquadro);
        }
        contenitore.hidden = false;
    }

    mostraRighe(dati, periodo, avvisi = {}) {
        const { mostraOpt } = this;
        const etichettePeriodo = avvisi.etichettePeriodo ?? null;
        const righe = mostraOpt ? this.gruppiOpt(dati, etichettePeriodo) : this.righeProprie(dati, etichettePeriodo);
        renderList(this.lista, righe, {
            columns: mostraOpt ? null : ['Misura', 'Voce', 'Conteggio dichiarato'],
            alwaysShowTools: mostraOpt,
            searchLabel: mostraOpt ? 'Cerca organizzazioni' : 'Cerca nei conteggi',
            placeholder: mostraOpt ? 'Organizzazione, misura o voce' : 'Misura o voce',
            filters: mostraOpt && new Set((dati || []).map(voce => voce.conteggio.misuraId)).size > 1 ? [{ key: 'misura', label: 'Misura', all: 'Tutte' }] : [],
            empty: VUOTO
        });
        const avvertenza = this.avvertenza();
        if (avvertenza) {
            avvertenza.hidden = false;
            avvertenza.textContent = notaConteggi(periodo, avvisi);
        }
    }

    pulisci() {
        this.esito.textContent = '';
        this.riprova.hidden = true;
        this.lista.hidden = true;
        this.correzione?.nascondi();
        const totali = this.mostraOpt ? document.getElementById('riepilogo-opt-totali') : null;
        if (totali) totali.hidden = true;
        const avvertenza = this.avvertenza();
        if (avvertenza) {
            avvertenza.hidden = true;
            avvertenza.textContent = '';
        }
    }

    /** Righe del periodo, nomi delle misure e, per il Banco, la rubrica delle OPT, letti insieme. */
    async leggi(params, richiesta) {
        const { mostraOpt, catalogo } = this;
        let catalogoNonAggiornato = false;
        const versioneCat = ++catalogo.versione;
        const [risposta, misRes, rubricaRes] = await Promise.all([
            // Il Banco riceve righe e totali dalla stessa lettura del server: i due riquadri non divergono.
            api(`/api/monitoraggio/conteggi-opt${mostraOpt ? '/riepilogo' : ''}?${params}`),
            catalogo.leggi().catch(causa => {
                registraErrore('Catalogo delle misure non aggiornato', causa);
                catalogoNonAggiornato = true;
                return null;
            }),
            mostraOpt ? leggiElenco('/api/utenze/rubrica?ruolo=OPT', () => leggiRubrica('OPT')).catch(ripiega('Rubrica delle OPT non disponibile', () => null)) : Promise.resolve(null)
        ]);
        if (richiesta !== this.progressivo) return null;
        if (versioneCat === catalogo.versione && misRes) catalogo.aggiorna(misRes);
        if (mostraOpt) this.rubrica = leggiRubricaAccount('OPT', rubricaRes);
        return { risposta, catalogoNonAggiornato };
    }

    async consulta(periodo) {
        const richiesta = ++this.progressivo;
        this.ultimoPeriodo = periodo;
        this.filtroInModifica = false;
        this.pulisci();
        const { anno, trimestre, annoFine, trimestreFine } = periodo;
        const params = new URLSearchParams({ anno, trimestre });
        if (!this.mostraOpt) params.set('optId', this.utenteId);
        try {
            aggiungiFinePeriodo(params, annoFine, trimestreFine, anno, trimestre);
        } catch (err) {
            this.esito.textContent = err.message;
            return;
        }
        if (this.submit) this.submit.disabled = true;
        try {
            const letto = await this.leggi(params, richiesta);
            if (!letto) return;
            await this.mostra(letto, periodo, richiesta);
        } catch (err) {
            if (richiesta !== this.progressivo) return;
            this.esito.textContent = err.message;
            this.riprova.hidden = false;
        } finally {
            if (this.submit && richiesta === this.progressivo) this.submit.disabled = false;
        }
    }

    /** Prima con i codici delle voci, poi, appena arrivano, con i nomi in vigore nel periodo. */
    async mostra({ risposta, catalogoNonAggiornato }, periodo, richiesta) {
        const { mostraOpt, lista } = this;
        const dati = mostraOpt ? risposta.righe : risposta;
        const misureNonRisolte = await this.catalogo.risolviMancanti(dati);
        if (richiesta !== this.progressivo) return;
        const avvisiBase = { catalogoNonAggiornato, misureNonRisolte };
        this.mostraRighe(dati, periodo, avvisiBase);
        lista.hidden = false;
        if (mostraOpt) this.mostraTotali(risposta.totali);
        else void this.correzione?.aggiorna(periodo, dati);
        void risolviEtichettePeriodo(periodo, dati).then(etichettePeriodo => {
            if (typeof document === 'undefined' || richiesta !== this.progressivo || lista.hidden || etichettePeriodo.size === 0) return;
            this.mostraRighe(dati, periodo, { ...avvisiBase, etichettePeriodo });
            if (mostraOpt) this.mostraTotali(risposta.totali, etichettePeriodo);
        });
    }

    /**
     * Collega il filtro del periodo.
     *
     * @returns {(anno: string|number, trimestre: string|number) => Promise<void> | undefined} aggiorna l'elenco dopo
     *     un salvataggio: ripete l'ultima consultazione o consulta il trimestre salvato, se il filtro non è in modifica
     */
    collega() {
        const { form, riprova } = this;
        form.addEventListener('submit', event => {
            event.preventDefault();
            return this.consulta({
                anno: form.elements.anno.value,
                trimestre: form.elements.trimestre.value,
                annoFine: form.elements.annoFine.value,
                trimestreFine: form.elements.trimestreFine.value
            });
        });
        form.addEventListener('input', () => {
            this.progressivo++;
            this.ultimoPeriodo = undefined;
            this.filtroInModifica = true;
            if (this.submit) this.submit.disabled = false;
            this.pulisci();
        });
        riprova.addEventListener('click', () => {
            if (!riprova.hidden && this.ultimoPeriodo) return this.consulta(this.ultimoPeriodo);
        });
        return (anno, trimestre) => {
            if (this.filtroInModifica) return;
            if (this.ultimoPeriodo) return this.consulta(this.ultimoPeriodo);
            form.elements.anno.value = anno;
            form.elements.trimestre.value = trimestre;
            form.elements.annoFine.value = '';
            form.elements.trimestreFine.value = '';
            return this.consulta({ anno, trimestre });
        };
    }
}

/**
 * Consultazione dei propri conteggi, sotto il modulo di inserimento della OPT, con «Correggi invio» per il trimestre
 * consultato (#420).
 *
 * @param {CatalogoConteggi} catalogo nomi delle misure
 * @param {string} utenteId account della OPT
 * @param {(correzione: object) => unknown} apriCorrezione apre il modulo precompilato per la misura scelta
 */
export function collegaConsultazioneOpt(catalogo, utenteId, apriCorrezione = () => undefined) {
    return new ConsultazioneConteggi(catalogo, {
        form: document.getElementById('filtro-conteggi-opt'),
        lista: document.getElementById('conteggi-lista'),
        esito: document.getElementById('conteggi-lettura-esito'),
        riprova: document.getElementById('conteggi-riprova'),
        mostraOpt: false,
        utenteId,
        correzione: BarraCorrezioneConteggi.collega(id => catalogo.nome(id), apriCorrezione)
    }).collega();
}

/** Riepilogo del Banco: conteggi di tutte le OPT per periodo, raggruppati per organizzazione, e totali. */
export async function initConsultazioneConteggi() {
    const rubrica = leggiRubricaAccount('OPT');
    const catalogo = new CatalogoConteggi('banco');
    catalogo.aggiorna(await catalogo.leggi().catch(ripiega('Catalogo delle misure non disponibile', () => null)));
    new ConsultazioneConteggi(catalogo, {
        form: document.getElementById('riepilogo-opt'),
        lista: document.getElementById('riepilogo-opt-lista'),
        esito: document.getElementById('riepilogo-opt-esito'),
        riprova: document.getElementById('riepilogo-opt-riprova'),
        mostraOpt: true,
        rubrica
    }).collega();
}
