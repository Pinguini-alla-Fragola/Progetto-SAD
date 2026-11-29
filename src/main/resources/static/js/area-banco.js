import { api } from './area-client.js';
import { formattaDataOra } from './formato-data.js';

const byId = id => document.getElementById(id);

function el(tag, testo, classe) {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = testo;
    if (classe) nodo.className = classe;
    return nodo;
}

for (const link of document.querySelectorAll('a[data-vai]')) {
    link.addEventListener('click', evento => {
        evento.preventDefault();
        document.querySelector(`.area-nav a[href="${link.hash}"]`)?.click();
    });
}

/* ---------------------------------------------------------------- panoramica */

const TAPPE = [['CREATA', 'Creata', 'Da prendere in carico'], ['PRESA_IN_CARICO', 'Presa in carico', 'Serve un erogatore'],
    ['IN_PROGRAMMAZIONE', 'In programmazione', 'Appuntamento da concordare']];
const MASSIMO_VOCI = 5;

function attesa(dal) {
    const ore = Math.max(0, Math.floor((Date.now() - Date.parse(dal)) / 3600000));
    if (ore < 1) return 'Meno di 1 ora';
    if (ore < 24) return ore === 1 ? '1 ora' : `${ore} ore`;
    const giorni = Math.floor(ore / 24);
    return giorni === 1 ? '1 giorno' : `${giorni} giorni`;
}

function apriCoda(stato) {
    document.querySelector('.area-nav a[href="#richieste"]').click();
    byId('richieste-tab-coda').click();
    const filtro = document.querySelector('#coda select[data-filter="stato"]');
    if (!filtro || ![...filtro.options].some(opzione => opzione.value === stato)) return;
    filtro.value = stato;
    filtro.dispatchEvent(new Event('change', { bubbles: true }));
}

async function mostraRichieste() {
    const coda = await api('/banco/richieste/coda');
    byId('pan-stati').replaceChildren(...TAPPE.map(([stato, nome, azione]) => {
        const numero = coda.filter(({ richiesta }) => richiesta.stato === stato).length;
        const voce = el('button', null, 'pan-stato');
        voce.type = 'button';
        voce.dataset.stato = stato;
        voce.disabled = !numero;
        voce.append(el('strong', String(numero)), el('span', nome, 'pan-stato-nome'), el('span', azione, 'pan-stato-azione'));
        voce.addEventListener('click', () => apriCoda(stato));
        return voce;
    }));
    const prime = [...coda].sort((a, b) => Date.parse(a.richiesta.inviataIl) - Date.parse(b.richiesta.inviataIl)).slice(0, MASSIMO_VOCI);
    const nomi = new Map(TAPPE);
    byId('pan-lista').replaceChildren(...prime.map(({ richiesta, optRichiedente, comune }) => {
        const voce = el('li');
        const link = el('a', richiesta.nomeMisura || 'Richiesta');
        link.href = '/richieste/' + encodeURIComponent(richiesta.id) + '?da=coda';
        const identita = el('div');
        identita.append(link, el('span', [optRichiedente, comune].filter(Boolean).join(', ')));
        const tempo = el('time', attesa(richiesta.inviataIl));
        tempo.dateTime = richiesta.inviataIl;
        tempo.title = 'Inviata il ' + formattaDataOra(richiesta.inviataIl);
        voce.append(identita, el('span', nomi.get(richiesta.stato), 'badge-stato badge-' + richiesta.stato.toLowerCase()), tempo);
        return voce;
    }));
    if (!prime.length) byId('pan-lista').append(el('li', 'Nessuna richiesta in corso.', 'pan-vuoto'));
}

function mostraAccount() {
    const righe = [...document.querySelectorAll('#account .account-row')];
    byId('pan-utenze').replaceChildren(...[['ATTIVO', 'Attivi'], ['IN_ATTESA_DI_ATTIVAZIONE', 'In attesa di attivazione'], ['REVOCATO', 'Revocati']]
        .map(([stato, nome]) => {
            const voce = el('div');
            voce.dataset.stato = stato;
            const etichetta = el('dt');
            etichetta.append(el('span', nome, 'status-label'));
            voce.append(etichetta, el('dd', String(righe.filter(riga => riga.dataset.stato === stato).length)));
            return voce;
        }));
}

async function mostraRicezioni() {
    const { elementi } = await api('/api/comunicazioni/inviate?pagina=0');
    const lista = el('ul', null, 'pan-barre');
    lista.append(...await Promise.all(elementi.slice(0, MASSIMO_VOCI).map(async messaggio => {
        const riscontri = await api('/api/comunicazioni/' + messaggio.id + '/riscontri');
        const confermate = riscontri.filter(riscontro => riscontro.confermataIl).length;
        const titolo = messaggio.titolo || 'Senza oggetto';
        const riga = el('li');
        riga.title = `${titolo}: ${confermate} di ${riscontri.length} hanno confermato`;
        const piena = el('span', null, 'pan-piena');
        piena.style.width = riscontri.length ? `${(confermate / riscontri.length) * 100}%` : '0';
        const traccia = el('span', null, 'pan-traccia');
        traccia.append(piena);
        riga.append(el('span', titolo, 'pan-nome'), traccia, el('strong', `${confermate} di ${riscontri.length}`));
        return riga;
    })));
    byId('pan-comunicazioni').replaceChildren(elementi.length ? lista : el('p', 'Nessuna comunicazione inviata.', 'pan-vuoto'));
}

async function aggiornaPanoramica() {
    mostraAccount();
    const esiti = await Promise.allSettled([mostraRichieste(), mostraRicezioni()]);
    for (const [indice, contenitore] of [byId('pan-stati'), byId('pan-comunicazioni')].entries()) {
        if (esiti[indice].status === 'rejected') {
            contenitore.replaceChildren(el('p', 'Dati non disponibili. Riapri la panoramica per riprovare.', 'picus-errore'));
        }
    }
}

if (byId('panoramica')) {
    document.querySelector('.area-nav a[href="#panoramica"]').addEventListener('click', aggiornaPanoramica);
    aggiornaPanoramica();
}

/* ---------------------------------------------------------------- offerte: elenco a sinistra, offerta a destra */

const consulta = byId('consulta-offerta');
if (consulta) {
    const select = consulta.elements.optId;
    const elenco = byId('offerte-opt-elenco');
    const cerca = byId('offerte-opt-cerca');
    const titolo = byId('offerta-scelta-nome').firstChild;
    const vuota = byId('offerta-vuota');
    const errore = byId('offerta-errore');
    const esito = consulta.querySelector('.picus-esito');

    const costruisci = () => {
        const voci = [...select.options].filter(opzione => opzione.value);
        byId('offerte-opt-conteggio').textContent = String(voci.length);
        elenco.replaceChildren(...voci.map(opzione => {
            const [, nome, riferimento] = opzione.textContent.match(/^(.*?)(?:\s*·\s*(.*)|\s*\((.*)\))?$/) ?? [];
            const voce = el('button', null, 'offerte-opt-voce');
            voce.type = 'button';
            voce.dataset.id = opzione.value;
            voce.append(el('strong', nome || opzione.textContent), el('span', riferimento ?? opzione.dataset.riferimento ?? ''));
            voce.setAttribute('aria-pressed', String(select.value === opzione.value));
            voce.addEventListener('click', () => {
                select.value = opzione.value;
                select.dispatchEvent(new Event('change', { bubbles: true }));
            });
            return voce;
        }));
        filtra();
    };
    const filtra = () => {
        const testo = cerca.value.trim().toLocaleLowerCase('it');
        for (const voce of elenco.children) voce.hidden = !voce.textContent.toLocaleLowerCase('it').includes(testo);
    };
    cerca.addEventListener('input', filtra);
    cerca.addEventListener('keydown', evento => { if (evento.key === 'Enter') evento.preventDefault(); });
    select.addEventListener('change', () => {
        for (const voce of elenco.children) {
            voce.setAttribute('aria-pressed', String(voce.dataset.id === select.value));
            if (voce.dataset.id === select.value) titolo.textContent = voce.querySelector('strong').textContent + ' ';
        }
        vuota.hidden = Boolean(select.value);
        byId('offerta-scelta-nome').querySelector('.vista-conteggio').textContent = '';
    });
    new MutationObserver(costruisci).observe(select, { childList: true });
    // L’esito resta disponibile ai lettori di schermo; gli errori si vedono accanto all’offerta.
    new MutationObserver(() => {
        errore.hidden = !esito.classList.contains('picus-errore');
        errore.textContent = errore.hidden ? '' : esito.textContent;
    }).observe(esito, { childList: true, characterData: true, subtree: true, attributes: true });
    costruisci();
}

/* ---------------------------------------------------------------- monitoraggio: il periodo proposto si consulta subito */

const monitoraggio = document.querySelector('.area-nav a[href="#rendicontazione"]');
if (monitoraggio) {
    let consultato = false;
    const avvia = () => {
        if (consultato || location.hash !== '#rendicontazione') return;
        consultato = true;
        for (const id of ['riepilogo-schede', 'riepilogo-opt']) byId(id)?.requestSubmit();
    };
    monitoraggio.addEventListener('click', () => setTimeout(avvia));
    window.addEventListener('hashchange', avvia);
    window.addEventListener('load', () => setTimeout(avvia, 400));
}

/* Elenco e totali condividono periodo ed esito: il blocco segue la vista aperta, comunque la si raggiunga. */
for (const blocco of document.querySelectorAll('[data-periodo-condiviso]')) {
    const viste = blocco.dataset.periodoCondiviso.split(' ').map(byId);
    const segui = () => {
        const aperta = viste.find(vista => !vista.hidden);
        if (aperta && !aperta.contains(blocco)) aperta.querySelector('.vista-testata').after(blocco);
    };
    const osservatore = new MutationObserver(segui);
    for (const vista of viste) osservatore.observe(vista, { attributes: true, attributeFilter: ['hidden'] });
    segui();
}
