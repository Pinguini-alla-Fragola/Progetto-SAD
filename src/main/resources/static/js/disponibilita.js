import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { caricaNomiComuni, contattoRispondibile, nomeComune } from './avvisi-operativi.js';
import { etichettaDiAttesa } from './attesa-contatto.js';

const etichetteEsito = {
    IN_ATTESA: 'In attesa',
    DISPONIBILE: 'Disponibile',
    NON_DISPONIBILE: 'Non disponibile',
    RITIRATO: 'Contatto ritirato'
};
const etichetteAmbito = {
    STESSO_COMUNE: 'Stesso comune',
    COMUNE_LIMITROFO: 'Comune limitrofo',
    CENTRO_PICUS_A_DISTANZA: 'Centro PICUS a distanza'
};
const etichetteDestinatario = { PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' };
const perId = id => document.getElementById(id);

function mostraErrore(causa, assente) {
    const errore = perId('errore-contatto');
    const messaggi = {
        401: 'La sessione è terminata. Accedi di nuovo dall’area di lavoro.',
        403: 'Non puoi accedere a questo contatto.',
        404: assente,
        409: 'Il contatto non è più aperto: ha già una risposta, il Banco l’ha ritirato o la richiesta non è più in presa in carico.'
    };
    errore.textContent = messaggi[causa.stato] || 'Operazione non riuscita. Riprova.';
    errore.hidden = false;
    errore.focus();
}

/** L'etichetta data, se c'è, prevale su quella dell'esito: lo storico dice da quanto un contatto è in attesa. */
function mostraEsito(elemento, esito, etichetta = '') {
    elemento.textContent = etichetta || etichetteEsito[esito] || esito;
    elemento.dataset.esito = esito;
    elemento.hidden = false;
}

function mostraRisposta(contatto, { spostaFocus = false, rispondibile = contatto.esito === 'IN_ATTESA' } = {}) {
    mostraEsito(perId('esito-contatto'), contatto.esito);
    const risposto = contatto.esito === 'DISPONIBILE' || contatto.esito === 'NON_DISPONIBILE';
    const chiuso = !risposto && !rispondibile;
    const avvisoChiuso = perId('avviso-contatto-chiuso');
    avvisoChiuso.hidden = !chiuso;
    if (chiuso && contatto.esito === 'RITIRATO') {
        avvisoChiuso.textContent = 'Il Banco ha ritirato questo contatto: non serve più una risposta.';
    }
    perId('sezione-azioni').hidden = !rispondibile;
    const conferma = perId('messaggio-conferma');
    conferma.hidden = !risposto;
    if (!risposto) return;
    const disponibile = contatto.esito === 'DISPONIBILE';
    conferma.dataset.esito = contatto.esito;
    perId('titolo-esito').textContent = disponibile ? 'Disponibilità comunicata' : 'Indisponibilità comunicata';
    perId('testo-esito').textContent = disponibile
        ? 'Hai comunicato la tua disponibilità al Banco.'
        : 'Hai comunicato la tua indisponibilità. Il Banco può interpellare un altro erogatore.';
    if (spostaFocus) perId('titolo-esito').focus();
}

async function mostraAssegnazione(contatto, { automatica = false } = {}) {
    if (contatto.esito !== 'DISPONIBILE') return;
    perId('attesa-assegnazione').hidden = false;
    try {
        const dettaglio = await api('/api/richieste/' + encodeURIComponent(contatto.richiestaId), { automatica });
        if (dettaglio.erogatoreAssegnatoId !== contatto.erogatoreId) return;
        perId('link-pratica-assegnata').href = '/richieste/' + encodeURIComponent(contatto.richiestaId) + '?da=assegnazioni';
        perId('assegnazione-contatto').hidden = false;
        perId('attesa-assegnazione').hidden = true;
    } catch (causa) {
        // Il 403 non distingue una pratica ancora in ricerca da una assegnata ad altri.
        if (causa.stato === 403) {
            perId('testo-attesa').textContent = 'La tua disponibilità è registrata. Il dettaglio della pratica non è consultabile da questo account.';
        } else {
            perId('testo-attesa').textContent = 'La disponibilità è registrata. Non è stato possibile aggiornare l’assegnazione. Ricarica la pagina per riprovare.';
        }
    }
}

/**
 * Rilettura automatica del contatto (#441): il ritiro del Banco o l'assegnazione della pratica compaiono da soli. Una
 * risposta in invio la mostra chi l'ha inviata. Se le azioni avevano il fuoco e spariscono, il fuoco va all'avviso.
 */
function aggiornamentoContatto(percorso, azioni, pulsanti) {
    return async ({ automatica = false } = {}) => {
        if (pulsanti.some(pulsante => pulsante.disabled)) return;
        const conFuoco = azioni.contains(document.activeElement);
        const dettaglio = await api(percorso, { automatica });
        mostraRisposta(dettaglio.contatto, { rispondibile: contattoRispondibile(dettaglio) });
        await mostraAssegnazione(dettaglio.contatto, { automatica });
        if (!conFuoco || !azioni.hidden) return;
        const avviso = perId('avviso-contatto-chiuso');
        const destinazione = avviso.hidden ? perId('titolo-esito') : avviso;
        destinazione.tabIndex = -1;
        destinazione.focus();
    };
}

async function collegaRisposta(contattoId, segui) {
    const percorso = '/api/contatti-disponibilita/' + encodeURIComponent(contattoId);
    const azioni = perId('sezione-azioni');
    const pulsanti = [...azioni.querySelectorAll('button')];
    try {
        const dettaglio = await api(percorso);
        perId('misura-titolo').textContent = dettaglio.nomeMisura || 'Nome della misura non disponibile';
        perId('comune-intervento').textContent = nomeComune(dettaglio.comuneCodice, await caricaNomiComuni());
        perId('tipo-destinatario').textContent = etichetteDestinatario[dettaglio.tipoDestinatario] || 'Non disponibile';
        perId('richiesta-id').textContent = dettaglio.contatto.richiestaId;
        perId('contatto-remoto').hidden = dettaglio.contatto.ambito !== 'CENTRO_PICUS_A_DISTANZA';
        perId('dati-contatto').hidden = false;
        const rispondibile = contattoRispondibile(dettaglio);
        mostraRisposta(dettaglio.contatto, { rispondibile });
        await mostraAssegnazione(dettaglio.contatto);
        // Il contatto cambia con il ritiro; l'assegnazione arriva come cambiamento della pratica.
        const aggiorna = aggiornamentoContatto(percorso, azioni, pulsanti);
        segui('contatti', aggiorna, { id: contattoId });
        segui('richieste', aggiorna, { id: dettaglio.contatto.richiestaId });
        if (!rispondibile) return;
    } catch (causa) {
        mostraErrore(causa, 'Il contatto non è disponibile.');
        return;
    } finally {
        perId('caricamento').hidden = true;
    }

    for (const pulsante of pulsanti) {
        pulsante.addEventListener('click', async () => {
            if (pulsante.disabled) return;
            pulsanti.forEach(azione => { azione.disabled = true; });
            azioni.setAttribute('aria-busy', 'true');
            const etichetta = pulsante.textContent;
            pulsante.textContent = 'Invio della risposta…';
            perId('errore-contatto').hidden = true;
            try {
                const disponibile = pulsante.dataset.disponibile === 'true';
                const contatto = await api(percorso + '/risposta', {
                    method: 'POST', body: { disponibile }
                });
                mostraRisposta(contatto, { spostaFocus: true });
                await mostraAssegnazione(contatto);
            } catch (causa) {
                mostraErrore(causa, 'Il contatto non è disponibile.');
                if ([401, 403, 404, 409].includes(causa.stato)) azioni.hidden = true;
            } finally {
                azioni.removeAttribute('aria-busy');
                pulsante.textContent = etichetta;
                pulsanti.forEach(azione => { azione.disabled = false; });
            }
        });
    }
}

/**
 * Storico dei contatti della richiesta; una rilettura non riuscita lascia quello mostrato e rilancia l'errore.
 * {@code automatica} marca la lettura come una di quelle che la pagina fa da sola (#441).
 */
async function caricaStorico(richiestaId, { rilettura = false, automatica = false } = {}) {
    const elenco = perId('storico-contatti');
    const modello = perId('modello-contatto');
    try {
        const contatti = await api('/api/richieste/' + encodeURIComponent(richiestaId) + '/contatti', { automatica });
        elenco.replaceChildren(...contatti.map(contatto => {
            const riga = modello.content.cloneNode(true);
            riga.querySelector('[data-campo=erogatore]').textContent = contatto.erogatoreId;
            riga.querySelector('[data-campo=ambito]').textContent = etichetteAmbito[contatto.ambito];
            mostraEsito(riga.querySelector('[data-campo=esito]'), contatto.esito, etichettaDiAttesa(contatto));
            return riga;
        }));
        perId('nessun-contatto').hidden = contatti.length !== 0;
    } catch (causa) {
        if (rilettura) throw causa;
        mostraErrore(causa, 'Lo storico dei contatti non è disponibile.');
    } finally {
        perId('caricamento').hidden = true;
    }
}

/**
 * Con un contatto, la risposta dell'erogatore; altrimenti lo storico dei contatti della richiesta. Entrambi si
 * rileggono da soli con gli aggiornamenti automatici (#441).
 *
 * @param {HTMLElement} [pagina] contenuto della pagina, con il contatto o la richiesta
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function avviaDisponibilita(pagina = perId('contenuto'), { segui = iscrivi } = {}) {
    segnalaFunzioniInattive();
    if (pagina.dataset.contattoId) return collegaRisposta(pagina.dataset.contattoId, segui);
    const { richiestaId } = pagina.dataset;
    // Ogni contatto cambiato arriva al Banco come cambiamento della sua richiesta.
    segui('richieste', ({ automatica } = {}) => caricaStorico(richiestaId, { rilettura: true, automatica }),
        { id: richiestaId });
    return caricaStorico(richiestaId);
}
