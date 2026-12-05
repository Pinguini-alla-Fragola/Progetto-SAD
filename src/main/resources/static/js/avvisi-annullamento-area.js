import { caricaLista, link, linkRichiesta, titoloApribile } from './richieste-area.js';
import { el as elemento } from './dom.js';
import { listRow } from './list-view.js';
import { aggiornaBadgeRichieste, letturaAvvisiDashboard, nomeComune, oraAvviso } from './avvisi-operativi.js';
import { formattaDataOra as data } from './formato-data.js';
import { EVENTI, ascolta } from './eventi-area.js';

/** Avvisi di annullamento delle richieste, con il contatore di quelli non ancora visti. */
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

/** Aprire la scheda degli avvisi li segna come visti e aggiorna il contatore. */
export function collegaContatoreAvvisi() {
    ascolta(EVENTI.SCHEDA_MOSTRATA, ({ pannello }) => {
        if (pannello?.id === 'richieste-view-avvisi') aggiornaBadgeAvvisi();
    });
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
            const letto = await letturaAvvisiDashboard().dettaglioAnnullamento(avviso);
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
        const { avvisi, comuni } = await letturaAvvisiDashboard().annullamenti();
        const visti = avvisiGiaVisti();
        avvisiRecenti = avvisi.map(({ avviso }) => Date.parse(avviso.registratoIl));
        aggiornaBadgeAvvisi();
        return avvisi.map(dato => rigaAnnullamento(dato, comuni, visti));
    }, 'Non hai ricevuto avvisi di annullamento.', [], { searchLabel: 'Cerca negli avvisi' });
}
