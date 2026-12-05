import { etichetta, link, mostraErroreLista, opzioniLista, riga, titoloApribile } from './richieste-area.js';
import { el as elemento } from './dom.js';
import { renderList, listRow } from './list-view.js';
import {
    aggiornaBadgeRichieste, avviaPollingDisponibilita, contattoRispondibile, letturaAvvisiDashboard, mostraContatoreDisponibilita,
    nomeComune, oraAvviso
} from './avvisi-operativi.js';
import { formattaDataOra as data } from './formato-data.js';

/** Richieste di disponibilità ricevute da OPT e operatori, con aggiornamento periodico e contatore. */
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
        const { contatti, comuni, inAttesa, incompleta } = await letturaAvvisiDashboard().disponibilita();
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
