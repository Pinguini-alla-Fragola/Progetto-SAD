import { formattaDataOra } from './formato-data.js';
import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { confermaOperazione, confermaPresaInCarico } from './conferma.js';
import { aggiornaRifiuto } from './accordo.js';
import { avviaMappaErogatori, normalizzaChiaveComune } from './mappa-erogatori.js';
import {
    avviaPollingDisponibilita, caricaNomiComuni, contattoRispondibile, creaLetturaAvvisi, mostraContatoreDisponibilita, nomeComune
} from './avvisi-operativi.js';
import { el as elemento } from './dom.js';
import { urlFotoOpt, caricaPosizioniOpt } from './mappa-sedi.js';

const etichette = {
    CREATA: 'Creata', PRESA_IN_CARICO: 'Presa in carico', IN_PROGRAMMAZIONE: 'In programmazione',
    CONFERMATA: 'Confermata', RIFIUTATA: 'Rifiutata', ANNULLATA: 'Annullata',
    IN_ATTESA: 'In attesa di risposta', DISPONIBILE: 'Disponibile', NON_DISPONIBILE: 'Non disponibile',
    RITIRATO: 'Contatto ritirato',
    STESSO_COMUNE: 'Stesso comune', COMUNE_LIMITROFO: 'Comune limitrofo',
    CENTRO_PICUS_A_DISTANZA: 'Centro PICUS a distanza',
    OPT: 'OPT', INTERNO_BANCO: 'Operatore interno del Banco', ESTERNO_PAGATO_BANCO: 'Operatore esterno del Banco'
};
export const etichetta = valore => etichette[valore] || valore;
const data = formattaDataOra;
const letturaAvvisi = creaLetturaAvvisi();

function linkRichiesta(id, vista) {
    return '/richieste/' + encodeURIComponent(id) + '?da=' + vista;
}

export { el as elemento } from './dom.js';
/** Titolo che apre il dettaglio: il suo overlay copre l'intera riga, le altre azioni restano sopra. */
function titoloApribile(testo, href) {
    const nodo = elemento('a', testo, 'riga-apri');
    nodo.href = href;
    return nodo;
}
export function link(testo, href) {
    const nodo = elemento('a', testo, 'btn btn-secondary btn-sm');
    nodo.href = href;
    return nodo;
}
export function pulsante(testo, azione, esito, conferma) {
    const nodo = elemento('button', testo, 'btn btn-primary btn-sm');
    nodo.type = 'button';
    nodo.addEventListener('click', async () => {
        nodo.disabled = true;
        let annullata = false;
        try {
            if (conferma && !await conferma()) { annullata = true; return; }
            esito.textContent = 'Operazione in corso…';
            esito.classList.remove('picus-errore');
            await azione();
        } catch (causa) {
            esito.textContent = causa.stato ? causa.message : 'Connessione interrotta. Aggiorna la vista per verificare l’esito.';
            esito.classList.add('picus-errore');
        } finally {
            nodo.disabled = false;
            if (annullata) nodo.focus();
        }
    });
    return nodo;
}
export function riga(titolo, dettagli, azioni, filtri = {}) {
    const nodo = elemento('article', null, 'picus-list-row');
    const testo = elemento('div');
    testo.append(elemento('strong', titolo), elemento('p', dettagli, 'picus-meta'));
    const controlli = elemento('div', null, 'picus-actions');
    controlli.append(...azioni);
    nodo.append(testo, controlli);
    return listRow(nodo, { filters: filtri });
}
async function caricaLista(id, carica, vuoto, filtri = [], opzioni = {}) {
    const box = document.getElementById(id);
    if (!box) return;
    box.setAttribute('aria-busy', 'true');
    const caricamento = elemento('p', 'Caricamento in corso…', 'picus-meta');
    caricamento.setAttribute('role', 'status');
    box.prepend(caricamento);
    try {
        renderList(box, await carica(), opzioniLista(id, vuoto, filtri, opzioni));
    } catch (causa) {
        mostraErroreLista(box, causa, () => caricaLista(id, carica, vuoto, filtri, opzioni));
    } finally {
        caricamento.remove();
        box.setAttribute('aria-busy', 'false');
    }
}

function opzioniLista(id, vuoto, filtri = [], opzioni = {}) {
    const utente = document.body?.dataset?.utente;
    return {
        empty: vuoto, searchLabel: 'Cerca nell’elenco',
        stateKey: utente && ['coda', 'richieste-mie', 'assegnazioni', 'avvisi-annullamento'].includes(id)
            ? 'picus.lista.' + utente + '.' + id : null,
        filters: filtri.map(key => ({ key, label: key === 'stato' ? 'Stato' : 'Area', labels: etichette })),
        ...opzioni
    };
}

function mostraErroreLista(box, causa, riprova) {
    const messaggio = elemento('p', causa.stato ? causa.message : 'Connessione interrotta. Riprova a caricare l’elenco.', 'picus-errore');
    messaggio.setAttribute('role', 'alert');
    const retry = elemento('button', 'Riprova', 'btn btn-secondary btn-sm');
    retry.type = 'button';
    retry.addEventListener('click', riprova);
    box.replaceChildren(messaggio, retry);
    if (causa.stato === 401) box.append(link('Accedi di nuovo', '/login'));
}

const STATI_CODA = ['CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE'];
const STATI_RICHIESTA = [...STATI_CODA, 'CONFERMATA', 'RIFIUTATA', 'ANNULLATA'];
const elenchiRichieste = new WeakMap();

/**
 * Elenco delle richieste chiesto al server una pagina alla volta: ricerca, stato e ordine valgono su tutta la coda
 * del Banco o su tutte le richieste della OPT. Una nuova chiamata ricarica la pagina mostrata con gli stessi filtri.
 */
export async function caricaRichieste(area) {
    const banco = area === 'banco';
    const box = document.getElementById(banco ? 'coda' : 'richieste-mie');
    if (!box) return;
    let elenco = elenchiRichieste.get(box);
    if (!elenco) {
        const utente = document.body?.dataset?.utente;
        elenco = new ElencoPaginato(box, {
            leggi: async parametri => {
                const dati = await api((banco ? '/banco/richieste/coda?' : '/api/richieste/mie?') + parametri);
                const richieste = banco
                    ? dati.elementi.map(r => ({ ...r.richiesta, optRichiedente: r.optRichiedente, comune: r.comune }))
                    : dati.elementi;
                return { ...dati, righe: richieste.map(r => rigaElenco(r, area)) };
            },
            cercaEtichetta: banco ? 'Cerca misura o OPT' : 'Cerca una richiesta',
            segnaposto: banco ? 'Misura, organizzazione o comune' : 'Misura',
            filtri: [{ chiave: 'stato', etichetta: 'Stato',
                voci: (banco ? STATI_CODA : STATI_RICHIESTA).map(stato => [stato, etichetta(stato)]) }],
            ordine: {
                iniziale: banco ? 'meno-recenti' : 'recenti',
                voci: [['meno-recenti', 'Ordine di arrivo'], ['recenti', 'Più recenti']]
            },
            colonne: banco ? ['Misura', 'OPT richiedente', 'Stato', 'Invio', 'Azioni'] : ['Misura', 'Stato', 'Invio'],
            nomi: ['richiesta', 'richieste'],
            vuoto: banco ? 'La coda è vuota. Le nuove richieste delle OPT compariranno qui.'
                : 'Non hai ancora inviato richieste. Seleziona «Nuova richiesta» per iniziare.',
            chiaveStato: utente ? 'picus.lista.' + utente + '.' + box.id : null
        });
        elenchiRichieste.set(box, elenco);
    }
    return elenco.carica();
}

function rigaElenco(r, area) {
    const azioni = [];
    if (area === 'banco' && r.stato === 'CREATA') {
        azioni.push(pulsante('Prendi in carico', async () => {
            await api('/api/richieste/' + r.id + '/presa-in-carico', { method: 'POST' });
            await caricaRichieste(area);
            document.getElementById('area-esito').textContent = 'Richiesta presa in carico.';
        }, document.getElementById('area-esito'), () => confermaPresaInCarico(r.nomeMisura, r.optRichiedente)));
    }
    return rigaRichiesta(r, azioni, area === 'banco', linkRichiesta(r.id, area === 'banco' ? 'coda' : 'mie'));
}

function rigaRichiesta(r, azioni, banco, href) {
    const nodo = elemento('article', null, 'request-row' + (banco ? '' : ' request-row-own'));
    nodo.dataset.richiestaId = r.id;
    const campo = (label, valore, classe) => {
        const box = elemento('div', null, classe);
        box.append(elemento('span', label, 'request-field-label'), valore);
        return box;
    };
    const misura = elemento('div');
    misura.append(titoloApribile(r.nomeMisura || 'Nome della misura non disponibile', href));
    if (r.comune) misura.append(elemento('span', r.comune, 'picus-meta'));
    nodo.append(campo('Misura', misura, 'request-measure'));
    if (banco) nodo.append(campo('OPT richiedente', elemento('strong', r.optRichiedente || 'OPT non disponibile'), 'request-organization'));
    const stato = elemento('span', etichetta(r.stato), 'badge-stato badge-' + r.stato.toLowerCase());
    nodo.append(campo('Stato', stato, 'request-status'));
    const orario = elemento('time');
    orario.dateTime = r.inviataIl;
    orario.textContent = formattaDataOra(r.inviataIl);
    nodo.append(campo('Data e ora', orario, 'request-date'));
    if (azioni.length || banco) {
        const controlli = elemento('div', null, 'picus-actions request-actions');
        controlli.append(...azioni);
        nodo.append(controlli);
    }
    return listRow(nodo, { filters: { stato: r.stato }, data: r });
}
let aggiornamentoDisponibilita;
let firmaDisponibilita;

export function caricaAvvisi() {
    const box = document.getElementById('assegnazioni');
    if (!box) return;
    aggiornamentoDisponibilita ??= aggiornaDisponibilita(box)
        .finally(() => { aggiornamentoDisponibilita = null; });
    return aggiornamentoDisponibilita;
}

export function avviaAggiornamentoDisponibilita() {
    avviaPollingDisponibilita(caricaAvvisi);
}

function oraAvviso(avviso) {
    const orario = elemento('time', data(avviso.registratoIl), 'picus-meta');
    orario.dateTime = avviso.registratoIl;
    return orario;
}

function rigaDisponibilita({ avviso, dettaglio, errore, ritiro, tardiva }, comuni) {
    if (!dettaglio) {
        return riga('Contatto non disponibile',
            errore === 'temporaneo' ? 'Aggiorna i contatti per riprovare.' : 'Il dettaglio di questo contatto non è consultabile.', []);
    }
    const contatto = dettaglio.contatto;
    const rispondibile = contattoRispondibile(dettaglio);
    const esito = contatto.esito;
    const titolo = dettaglio.nomeMisura || 'Nome della misura non disponibile';
    const comune = nomeComune(dettaglio.comuneCodice, comuni);
    const nodo = elemento('article', null, 'picus-list-row availability-row');
    const riepilogo = elemento('div');
    const intestazione = elemento('div', null, 'availability-heading');
    const stato = elemento('span', etichetta(esito), 'badge-stato');
    stato.dataset.esito = esito;
    const href = '/richieste/contatti/' + encodeURIComponent(contatto.id) + '?da=assegnazioni';
    // Tutta la riga apre il contatto; resta in vista solo «Rispondi», quando c'è ancora da rispondere.
    intestazione.append(titoloApribile(titolo, href), stato);
    riepilogo.append(intestazione, elemento('p', [comune, etichetta(contatto.ambito)].filter(Boolean).join(' · '), 'picus-meta'),
        oraAvviso(avviso));
    if (esito === 'RITIRATO' && ritiro) {
        const nota = elemento('p', 'Ritirato il ', 'picus-meta');
        nota.append(oraAvviso(ritiro));
        riepilogo.append(nota);
    }
    if (esito === 'RITIRATO' && tardiva) {
        const nota = elemento('p', 'Risposta arrivata dopo il ritiro, non registrata: ', 'picus-meta');
        nota.append(oraAvviso(tardiva));
        riepilogo.append(nota);
    }
    nodo.append(riepilogo);
    if (rispondibile) {
        const azioni = elemento('div', null, 'picus-actions');
        azioni.append(link('Rispondi', href));
        nodo.append(azioni);
    }
    return listRow(nodo, {
        text: [titolo, comune, dettaglio.comuneCodice, etichetta(esito), etichetta(contatto.ambito), data(avviso.registratoIl), contatto.richiestaId].join(' '),
        filters: { stato: esito, ambito: contatto.ambito }
    });
}

async function aggiornaDisponibilita(box) {
    const stato = document.getElementById('stato-disponibilita');
    const primaLettura = firmaDisponibilita == null;
    if (primaLettura) {
        box.setAttribute('aria-busy', 'true');
        stato.textContent = 'Caricamento dei contatti…';
    }
    try {
        const { contatti, comuni, inAttesa, incompleta } = await letturaAvvisi.disponibilita();
        const badge = document.getElementById('contatore-disponibilita');
        if (badge) mostraContatoreDisponibilita(badge, document.getElementById('attesa-disponibilita'), inAttesa);
        if (badge) aggiornaBadgeRichieste();
        const avvertimento = incompleta ? 'Alcuni contatti non sono aggiornati. Puoi riprovare con «Aggiorna».' : '';
        if (stato.textContent !== avvertimento) stato.textContent = avvertimento;
        const firma = JSON.stringify(contatti.map(dato => [dato, comuni.get(dato.dettaglio?.comuneCodice)]));
        if (firmaDisponibilita === firma) return;
        const collegamento = document.activeElement?.closest('.availability-row a');
        const lista = renderList(box, contatti.map(dato => rigaDisponibilita(dato, comuni)),
            opzioniLista('assegnazioni', 'Nessuna richiesta di disponibilità ricevuta.', ['stato', 'ambito']));
        if (collegamento && !collegamento.isConnected) {
            const sostituto = [...box.querySelectorAll('.availability-row:not([hidden]) a')]
                .find(azione => azione.href === collegamento.href);
            (sostituto ?? lista.search).focus({ preventScroll: true });
        }
        firmaDisponibilita = firma;
    } catch (causa) {
        const errore = primaLettura ? '' : 'Impossibile aggiornare i contatti. Puoi riprovare con «Aggiorna».';
        if (stato.textContent !== errore) stato.textContent = errore;
        if (primaLettura) mostraErroreLista(box, causa, caricaAvvisi);
    } finally {
        if (primaLettura) box.setAttribute('aria-busy', 'false');
    }
}

const chiaveAvvisi = () => 'picus.avvisi-visti.' + document.body.dataset.utente;
let avvisiRecenti = [];

function aggiornaBadgeAvvisi() {
    const badge = document.getElementById('contatore-avvisi');
    if (!badge) return;
    const scheda = document.getElementById('richieste-tab-avvisi');
    const aperta = scheda?.getAttribute('aria-selected') === 'true' && !document.getElementById('richieste')?.hidden;
    try {
        if (aperta && avvisiRecenti.length) localStorage.setItem(chiaveAvvisi(), String(Math.max(...avvisiRecenti)));
        const visti = Number(localStorage.getItem(chiaveAvvisi())) || 0;
        const nuovi = avvisiRecenti.filter(istante => istante > visti).length;
        badge.hidden = !nuovi;
        badge.textContent = nuovi ? String(nuovi) : '';
        badge.setAttribute('aria-label', nuovi === 1 ? '1 avviso nuovo' : nuovi + ' avvisi nuovi');
    } catch { badge.hidden = true; }
    aggiornaBadgeRichieste();
}

/** Nel menu «Richieste» riassume ciò che aspetta: disponibilità senza risposta e avvisi nuovi. */
function aggiornaBadgeRichieste() {
    const voce = document.querySelector('.area-nav a[href="#richieste"]');
    if (!voce) return;
    const totale = ['contatore-disponibilita', 'contatore-avvisi']
        .reduce((somma, id) => somma + (Number(document.getElementById(id)?.textContent) || 0), 0);
    voce.querySelector('.contatore-notifiche')?.remove();
    if (!totale) return;
    const badge = elemento('span', String(totale), 'contatore-notifiche');
    badge.setAttribute('aria-label', totale === 1 ? '1 novità' : totale + ' novità');
    voce.append(badge);
}

if (typeof document !== 'undefined') {
    document.getElementById('richieste-tab-avvisi')?.addEventListener('click', () => setTimeout(aggiornaBadgeAvvisi));
}

const etichetteDestinatario = { PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' };

function avvisiGiaVisti() {
    try { return Number(localStorage.getItem(chiaveAvvisi())) || 0; } catch { return Number.POSITIVE_INFINITY; }
}

function icona(nome) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    const uso = document.createElementNS('http://www.w3.org/2000/svg', 'use');
    uso.setAttribute('href', '/img/icons.svg#' + nome);
    svg.append(uso);
    return svg;
}

/** Avviso di annullamento: cosa è stato annullato, dove, e l'eventuale appuntamento che non vale più. */
function rigaAnnullamento({ avviso, dettaglio, errore, differito }, comuni, visti) {
    const nodo = elemento('article', null, 'picus-list-row avviso-annullamento');
    const nuovo = Date.parse(avviso.registratoIl) > visti;
    if (nuovo) nodo.dataset.nuovo = 'true';
    const segno = elemento('span', null, 'avviso-segno');
    segno.append(icona('close'));
    const corpo = elemento('div', null, 'avviso-corpo');
    const testa = elemento('div', null, 'avviso-testa');
    // Misura e comune arrivano con l'avviso: la riga resta ricercabile anche prima di leggerne il dettaglio.
    const titolo = dettaglio?.richiesta.nomeMisura || avviso.nomeMisura || 'Richiesta annullata';
    testa.append(dettaglio ? titoloApribile(titolo, linkRichiesta(avviso.richiestaId, 'avvisi')) : elemento('strong', titolo),
        elemento('span', 'Annullata', 'badge-stato badge-annullata'));
    if (nuovo) testa.append(elemento('span', 'Nuovo', 'avviso-nuovo'));
    corpo.append(testa);
    const testi = [];
    if (dettaglio) {
        const fatti = elemento('ul', null, 'avviso-fatti');
        const fatto = (nome, testo) => {
            if (!testo) return;
            const voce = elemento('li');
            voce.append(icona(nome), elemento('span', testo));
            fatti.append(voce);
            testi.push(testo);
        };
        fatto('pin', nomeComune(dettaglio.comuneCodice, comuni));
        fatto('people', etichetteDestinatario[dettaglio.tipoDestinatario]);
        fatto('calendar', dettaglio.richiesta.inviataIl && 'Inviata il ' + data(dettaglio.richiesta.inviataIl));
        corpo.append(fatti);
        if (dettaglio.accordo?.dataOra) {
            const accordo = elemento('p', null, 'avviso-accordo');
            accordo.append(icona('clock'), elemento('span', 'Appuntamento del ' + data(dettaglio.accordo.dataOra)
                + (dettaglio.accordo.luogo ? ' · ' + dettaglio.accordo.luogo : '') + ' non più valido.'));
            corpo.append(accordo);
        }
    } else if (differito) {
        // Avviso meno recente: il dettaglio si legge solo se serve, così la lista compare subito.
        const comune = avviso.comuneCodice && nomeComune(avviso.comuneCodice, comuni);
        if (comune) {
            const fatti = elemento('ul', null, 'avviso-fatti');
            const voce = elemento('li');
            voce.append(icona('pin'), elemento('span', comune));
            fatti.append(voce);
            corpo.append(fatti);
            testi.push(comune);
        }
        const esito = elemento('p', null, 'picus-meta');
        esito.setAttribute('role', 'status');
        const mostra = elemento('button', 'Mostra dettaglio', 'btn btn-secondary btn-sm');
        mostra.type = 'button';
        mostra.addEventListener('click', async () => {
            mostra.disabled = true;
            esito.textContent = 'Caricamento del dettaglio…';
            const letto = await letturaAvvisi.dettaglioAnnullamento(avviso);
            const aggiornata = rigaAnnullamento(letto, comuni, visti);
            nodo.replaceChildren(...aggiornata.childNodes);
            nodo.listText = aggiornata.listText;
        });
        corpo.append(esito, mostra);
    } else {
        corpo.append(elemento('p', errore === 'temporaneo'
            ? 'Dettaglio temporaneamente non disponibile. Aggiorna gli avvisi per riprovare.'
            : 'Il dettaglio di questa richiesta non è consultabile.', 'picus-meta'));
    }
    const lato = elemento('div', null, 'avviso-lato');
    const quando = elemento('span', 'Avvisato il', 'avviso-quando');
    quando.append(oraAvviso(avviso));
    lato.append(quando);
    if (dettaglio) lato.append(link('Apri', linkRichiesta(avviso.richiestaId, 'avvisi')));
    nodo.append(segno, corpo, lato);
    return listRow(nodo, { text: [titolo, ...testi, data(avviso.registratoIl)].join(' ') });
}

export async function caricaAvvisiAnnullamento() {
    return caricaLista('avvisi-annullamento', async () => {
        const { avvisi, comuni } = await letturaAvvisi.annullamenti();
        const visti = avvisiGiaVisti();
        avvisiRecenti = avvisi.map(({ avviso }) => Date.parse(avviso.registratoIl));
        aggiornaBadgeAvvisi();
        return avvisi.map(dato => rigaAnnullamento(dato, comuni, visti));
    }, 'Non hai ricevuto avvisi di annullamento.', [], { searchLabel: 'Cerca negli avvisi' });
}
const SVG = 'http://www.w3.org/2000/svg';
function forma(nome, attributi) {
    const nodo = document.createElementNS(SVG, nome);
    for (const [chiave, valore] of Object.entries(attributi)) nodo.setAttribute(chiave, valore);
    return nodo;
}

/** Lo stesso segno della mappa: Banco per gli interni, municipio per gli esterni, foto o simbolo per le OPT. */
function segnoErogatore(e, posizione) {
    const tipo = e.tipo === 'INTERNO_BANCO' ? 'banco' : e.tipo === 'ESTERNO_PAGATO_BANCO' ? 'municipio' : 'opt';
    const segno = elemento('span', null, 'erogatore-segno sede-' + tipo);
    segno.setAttribute('aria-hidden', 'true');
    if (tipo === 'opt' && posizione?.fotoVersione != null) {
        const foto = elemento('img');
        foto.src = urlFotoOpt(e.accountId, posizione.fotoVersione);
        foto.alt = '';
        foto.width = 40;
        foto.height = 40;
        foto.loading = 'lazy';
        foto.decoding = 'async';
        segno.classList.add('erogatore-segno-foto');
        segno.append(foto);
        return segno;
    }
    const svg = forma('svg', { viewBox: '-20 -20 40 40', focusable: 'false' });
    if (tipo === 'banco') {
        svg.append(forma('rect', { class: 'sede-fondo', x: -17, y: -17, width: 34, height: 34, rx: 9 }),
            forma('path', { class: 'sede-picus', d: 'M-8.5 9V-8.5h6.5a5 5 0 0 1 0 10h-6.5' }),
            forma('circle', { class: 'sede-picus-punto', cx: 8, cy: 8, r: 2.2 }));
    } else if (tipo === 'municipio') {
        svg.append(forma('rect', { class: 'sede-fondo', x: -16, y: -16, width: 32, height: 32, rx: 8 }),
            forma('path', { class: 'sede-glifo', d: 'M-9-3.5 0-9l9 5.5Zm1.5 3v7m5-7v7m5-7v7m5-7v7M-10 9.5h20' }));
    } else {
        svg.append(forma('circle', { class: 'sede-fondo', r: 17 }),
            forma('path', { class: 'sede-glifo', d: 'M-4.5-2.5a3.5 3.5 0 1 0 0-.01M-11 9v-1.5a5.5 5.5 0 0 1 5.5-5.5h2a5.5 5.5 0 0 1 5.5 5.5V9m2.5-17a3.5 3.5 0 0 1 0 7m2.5 3a5.5 5.5 0 0 1 3 5V9' }));
    }
    segno.append(svg);
    return segno;
}
/** Ritiro del contatto in attesa: l’erogatore riceve un avviso e non è più tra i candidati della richiesta. */
function pulsanteRitiro(id, attesa, erogatore, esito) {
    const nodo = pulsante('Ritira contatto', async () => {
        await api('/api/richieste/' + id + '/contatti/' + encodeURIComponent(attesa.id) + '/ritiro', { method: 'POST' });
        location.reload();
    }, esito, () => confermaOperazione({
        titolo: 'Ritirare il contatto?', richiesta: erogatore || 'Erogatore interpellato',
        testo: 'L’erogatore riceve un avviso e non potrà più rispondere. Non comparirà più tra i candidati di questa richiesta.',
        azione: 'Ritira contatto', pericolo: true
    }));
    nodo.className = 'btn btn-secondary btn-sm';
    return nodo;
}

export async function avviaCoordinamento(pagina) {
    // Comandi ammessi dallo stato e consentiti all'account, calcolati dal server.
    const ammesse = new Set((pagina.dataset.azioni || '').split(' ').filter(Boolean));
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    const azioni = document.getElementById('coordinamento-azioni');
    const esito = document.getElementById('coordinamento-esito');
    if (ammesse.has('PRENDI_IN_CARICO')) {
        azioni.append(pulsante('Prendi in carico', async () => {
            await api('/api/richieste/' + id + '/presa-in-carico', { method: 'POST' });
            location.reload();
        }, esito, () => confermaPresaInCarico(pagina.dataset.misura, pagina.dataset.opt)));
        return;
    }
    if (ammesse.has('CONFERMA')) {
        esito.textContent = 'Concorda l’appuntamento con le parti, poi registra l’accordo.';
        return;
    }
    if (!ammesse.has('INTERPELLA')) return;
    esito.textContent = 'Caricamento dei contatti…';
    try {
        const [contatti, candidati, comuni] = await Promise.all([
            api('/api/richieste/' + id + '/contatti'),
            api('/api/richieste/' + id + '/candidati'),
            caricaNomiComuni()
        ]);
        aggiornaRifiuto(contatti, candidati);
        const ultimi = new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
        const attesa = contatti.find(c => c.esito === 'IN_ATTESA');
        const opzioniListaCandidati = {
            empty: 'Nessun erogatore compatibile al momento.',
            searchLabel: 'Cerca nell’elenco',
            filters: [{ key: 'ambito', label: 'Area di erogazione', labels: etichette }]
        };
        const righeCandidati = [];
        const boxCandidati = document.getElementById('candidati');
        const mappaSezione = document.getElementById('sezione-mappa-erogatori');

        const avanzamento = document.getElementById('rifiuto-avanzamento');
        if (avanzamento) {
            avanzamento.max = Math.max(1, candidati.length);
            avanzamento.value = candidati.filter(({ erogatore: e }) =>
                ultimi.get(e.accountId + '|' + e.ambito)?.esito === 'NON_DISPONIBILE').length;
        }

        if (attesa) {
            const erogatore = candidati.find(({ erogatore: e }) => e.accountId === attesa.erogatoreId
                && e.ambito === attesa.ambito)?.erogatore.nomeVisualizzato;
            esito.textContent = erogatore ? 'In attesa della risposta di ' + erogatore + '.' : 'In attesa della risposta dell’erogatore.';
            if (ammesse.has('RITIRA_CONTATTO')) azioni.append(pulsanteRitiro(id, attesa, erogatore, esito));
        } else {
            esito.textContent = candidati.some(({ erogatore: e }) => ultimi.get(e.accountId + '|' + e.ambito)?.esito === 'DISPONIBILE')
                ? 'C’è un erogatore disponibile: assegnagli la richiesta.'
                : candidati.length ? 'Scegli un erogatore e chiedigli la disponibilità.' : 'Nessun erogatore compatibile al momento.';
        }
        const titoloCandidati = document.getElementById('titolo-candidati');
        if (titoloCandidati) titoloCandidati.hidden = false;

        let mappa = null;
        const localiDaValutare = candidati.some(({ erogatore: e }) => e.ambito !== 'CENTRO_PICUS_A_DISTANZA'
            && ultimi.get(e.accountId + '|' + e.ambito)?.esito !== 'NON_DISPONIBILE');
        const descriviCarico = c => c.caricoAppuntamenti === 1 ? '1 appuntamento confermato'
            : c.caricoAppuntamenti ? c.caricoAppuntamenti + ' appuntamenti confermati' : 'Nessun appuntamento confermato';
        /** Le stesse azioni nell'elenco e nel pannello della mappa; l'esito compare dove si è premuto. */
        const azioniCandidato = (c, esitoAzione = esito) => {
            const e = c.erogatore;
            const ultimo = ultimi.get(e.accountId + '|' + e.ambito);
            const bottoni = [];
            if (!attesa) {
                bottoni.push(ultimo?.esito === 'DISPONIBILE' ? pulsante('Assegna richiesta', async () => {
                    await api('/api/contatti-disponibilita/' + ultimo.id + '/assegnazione', { method: 'POST' });
                    location.reload();
                }, esitoAzione) : pulsante(ultimo ? 'Chiedi di nuovo' : 'Chiedi disponibilità', async () => {
                    await api('/api/richieste/' + id + '/contatti', {
                        method: 'POST', body: { erogatoreId: e.accountId, ambito: e.ambito }
                    });
                    location.reload();
                }, esitoAzione));
                if (ultimo?.esito === 'NON_DISPONIBILE') bottoni[0].className = 'btn btn-secondary btn-sm';
            }
            if (e.ambito === 'CENTRO_PICUS_A_DISTANZA' && localiDaValutare) bottoni.forEach(button => { button.disabled = true; });
            return bottoni;
        };
        // Le sedi delle OPT servono sia alle foto dell'elenco sia alla mappa: si leggono una volta sola.
        const idsOpt = candidati.map(c => c.erogatore).filter(e => e.tipo === 'OPT').map(e => e.accountId);
        const posizioniOpt = caricaPosizioniOpt(idsOpt, url => api(url));
        const { posizioni } = await posizioniOpt;
        await caricaLista('candidati', async () => {
            const costruite = candidati.map(c => {
                const e = c.erogatore;
                const ultimo = ultimi.get(e.accountId + '|' + e.ambito);
                const remoto = e.ambito === 'CENTRO_PICUS_A_DISTANZA';
                const remotoBloccato = remoto && localiDaValutare;
                const bottoni = azioniCandidato(c);

                const nodo = elemento('article', null, 'picus-list-row erogatore');
                nodo.dataset.ambito = e.ambito;
                if (ultimo) nodo.dataset.esito = ultimo.esito;
                nodo.dataset.comuneChiave = remoto ? '__remoto__' : normalizzaChiaveComune(e.comuneCodice);
                const testo = elemento('div', null, 'erogatore-testo');
                const comune = nomeComune(e.comuneCodice, comuni);
                const carico = descriviCarico(c);
                testo.append(elemento('strong', e.nomeVisualizzato),
                    elemento('p', remoto ? 'Centro PICUS, a distanza' : comune + ' · ' + etichetta(e.ambito), 'erogatore-luogo'),
                    elemento('p', [etichetta(e.tipo), carico].join(' · '), 'picus-meta'));
                if (ultimo) {
                    const stato = elemento('span', etichetta(ultimo.esito), 'badge-stato');
                    stato.dataset.esito = ultimo.esito;
                    testo.append(stato);
                }
                if (remotoBloccato) testo.append(elemento('p', 'Si sblocca dopo aver sentito gli erogatori locali.', 'erogatore-nota'));
                const controlli = elemento('div', null, 'picus-actions');
                controlli.append(...bottoni);
                nodo.append(segnoErogatore(e, posizioni.get(e.accountId)), testo, controlli);
                if (!remoto) {
                    nodo.addEventListener?.('pointerenter', () => mappa?.evidenziaComune?.(nodo.dataset.comuneChiave));
                    nodo.addEventListener?.('pointerleave', () => mappa?.evidenziaComune?.(null));
                }
                return listRow(nodo, { filters: { ambito: e.ambito } });
            });
            righeCandidati.push(...costruite);
            return costruite;
        }, opzioniListaCandidati.empty, ['ambito']);

        if (mappaSezione) {
            mappa = await avviaMappaErogatori({
                sezione: mappaSezione,
                candidati,
                contatti,
                posizioniOptPronte: posizioniOpt,
                descriviCandidato: ({ candidato: c, ultimo }) => ({
                    meta: [c.erogatore.ambito === 'CENTRO_PICUS_A_DISTANZA' ? 'A distanza' : etichetta(c.erogatore.ambito),
                        descriviCarico(c)].join(' · '),
                    esito: ultimo?.esito,
                    testoEsito: ultimo ? etichetta(ultimo.esito) : ''
                }),
                azioniCandidato: ({ candidato: c }) => {
                    const esitoPannello = elemento('p', null, 'mappa-pannello-esito');
                    esitoPannello.setAttribute('role', 'status');
                    return [...azioniCandidato(c, esitoPannello), esitoPannello];
                },
                onSelezionaComune: chiave => {
                    if (!boxCandidati) return;
                    const filtrate = chiave
                        ? righeCandidati.filter(r => r.dataset.comuneChiave === chiave)
                        : righeCandidati;
                    renderList(boxCandidati, filtrate, {
                        ...opzioniListaCandidati,
                        empty: chiave ? 'Nessun erogatore in questo comune.' : opzioniListaCandidati.empty
                    });
                }
            }).catch(() => null);
        }
        const aggiorna = link('Aggiorna', location.pathname + location.search);
        aggiorna.className = 'btn btn-ghost btn-sm';
        azioni.append(aggiorna);
    } catch (causa) {
        esito.textContent = causa.stato ? causa.message : 'Connessione interrotta. Ricarica per aggiornare i contatti.';
        esito.classList.add('picus-errore');
        azioni.append(link('Riprova', location.pathname + location.search));
    }
}
