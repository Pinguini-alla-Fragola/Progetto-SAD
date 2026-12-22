import { iscrivi, iscriviELeggi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { contattoRispondibile } from './avvisi-operativi.js';
import { etichettaDiAttesa } from './attesa-contatto.js';
import { avviaAttesa } from './attesa-pulsante.js';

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

function mostraRisposta(contatto, { spostaFocus = false, rispondibile = contatto.esito === 'IN_ATTESA', assegnato = false } = {}) {
    mostraEsito(perId('esito-contatto'), contatto.esito, contatto.esito === 'IN_ATTESA' ? 'Da dare' : '');
    const risposto = contatto.esito === 'DISPONIBILE' || contatto.esito === 'NON_DISPONIBILE';
    const chiuso = !risposto && !rispondibile;
    const avvisoChiuso = perId('avviso-contatto-chiuso');
    avvisoChiuso.hidden = !chiuso;
    if (chiuso && contatto.esito === 'RITIRATO') {
        avvisoChiuso.textContent = 'Il Banco ha ritirato questo contatto: non serve più una risposta.';
    }
    perId('sezione-azioni').hidden = !rispondibile;
    mostraPasso(contatto.esito, { rispondibile, chiuso, assegnato });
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

/**
 * Fascia in alto, tagliando provvisorio e passi della pagina del contatto, secondo la risposta e l'assegnazione. È
 * l'unica copia dei testi: il server indica solo la chiave del passo iniziale in `data-passo`.
 */
const PASSI_CONTATTO = {
    daRispondere: { testo: 'Il Banco ti chiede se puoi erogare questa misura.', nota: '', tono: '', segno: 'requests', ora: 0 },
    DISPONIBILE: { testo: 'Hai dato la tua disponibilità.', nota: 'Ricevi un avviso se il Banco sceglie te.',
        tono: 'pratica-passo-neutro', segno: 'clock', ora: 1 },
    NON_DISPONIBILE: { testo: 'Hai detto che non puoi erogare la misura.', nota: 'Il Banco contatta un altro erogatore.',
        tono: 'pratica-passo-neutro', segno: 'info', ora: -1 },
    RITIRATO: { testo: 'Il Banco ha ritirato questo contatto.', nota: '', tono: 'pratica-passo-neutro', segno: 'info', ora: -1 },
    chiuso: { testo: 'Questo contatto non è più aperto alle risposte.', nota: '', tono: 'pratica-passo-neutro', segno: 'info',
        ora: -1 },
    assegnato: { testo: 'Il Banco ti ha assegnato la richiesta.', nota: 'Concorda data e luogo nella pagina della richiesta.',
        tono: 'pratica-passo-fatto', segno: 'check', ora: -1 }
};

function mostraPasso(esito, { rispondibile = false, chiuso = false, assegnato = false } = {}) {
    let chiave = esito;
    if (assegnato) chiave = 'assegnato';
    else if (rispondibile) chiave = 'daRispondere';
    else if (chiuso && esito !== 'RITIRATO') chiave = 'chiuso';
    disegnaPasso(chiave);
}

function disegnaPasso(chiave) {
    const passo = PASSI_CONTATTO[chiave] ?? PASSI_CONTATTO.chiuso;
    const fascia = perId('fascia-contatto');
    if (!fascia) return;
    fascia.className = passo.tono ? 'pratica-passo ' + passo.tono : 'pratica-passo';
    perId('segno-contatto')?.setAttribute('href', '/img/icons.svg#' + passo.segno);
    perId('passo-contatto').textContent = passo.testo;
    perId('nota-contatto').textContent = passo.nota;
    perId('appuntamento-contatto').hidden = passo.ora < 0;
    const passi = perId('passi-richiesta');
    if (!passi) return;
    passi.hidden = passo.ora < 0;
    [...(passi.querySelectorAll?.('li') ?? [])].forEach((voce, indice) => {
        voce.className = indice < passo.ora ? 'fatto' : (indice === passo.ora ? 'ora' : '');
        if (indice === passo.ora) voce.setAttribute('aria-current', 'step');
        else voce.removeAttribute('aria-current');
        const fatto = voce.querySelector('[data-fatto]');
        if (fatto) fatto.hidden = indice >= passo.ora;
    });
}

async function mostraAssegnazione(contatto, { automatica = false, superato = () => false } = {}) {
    if (contatto.esito !== 'DISPONIBILE') return;
    perId('attesa-assegnazione').hidden = false;
    try {
        const dettaglio = await api('/api/richieste/' + encodeURIComponent(contatto.richiestaId), { automatica });
        if (superato() || dettaglio.erogatoreAssegnatoId !== contatto.erogatoreId) return;
        perId('link-pratica-assegnata').href = '/richieste/' + encodeURIComponent(contatto.richiestaId) + '?da=assegnazioni';
        perId('assegnazione-contatto').hidden = false;
        perId('attesa-assegnazione').hidden = true;
        mostraPasso(contatto.esito, { assegnato: true });
    } catch (causa) {
        if (superato()) return;
        // Il 403 non distingue una pratica ancora in ricerca da una assegnata ad altri.
        if (causa.stato === 403) {
            perId('testo-attesa').textContent = 'La tua disponibilità è registrata. Il dettaglio della pratica non è consultabile da questo account.';
        } else {
            perId('testo-attesa').textContent = 'La disponibilità è registrata. Non è stato possibile aggiornare l’assegnazione. Ricarica la pagina per riprovare.';
        }
    }
}

/**
 * Ordine degli esiti sulla pagina del contatto: lettura iniziale, riletture automatiche e invio della risposta prendono
 * un turno quando partono. Il loro esito, riuscito o in errore, si applica solo se nessuna operazione partita dopo ha
 * già aggiornato la pagina; uno superato lascia come sono azioni, conferma e fuoco.
 */
function turni() {
    let ultimo = 0;
    let applicato = 0;
    return () => {
        const turno = ++ultimo;
        const superato = () => applicato > turno;
        return {
            superato,
            applica() {
                if (superato()) return false;
                applicato = turno;
                return true;
            }
        };
    };
}

/**
 * Rilettura automatica del contatto (#441): il ritiro del Banco o l'assegnazione della pratica compaiono da soli. Una
 * risposta in invio la mostra chi l'ha inviata. Se le azioni avevano il fuoco e spariscono, il fuoco va all'avviso.
 */
function aggiornamentoContatto(percorso, azioni, pulsanti, nuovoTurno) {
    return async ({ automatica = false } = {}) => {
        if (pulsanti.some(pulsante => pulsante.disabled)) return;
        const conFuoco = azioni.contains(document.activeElement);
        const turno = nuovoTurno();
        // Una lettura propria, non quella iniziale ancora in corso: il suo esito deve essere più recente del turno.
        const dettaglio = await api(percorso, { automatica, condividi: false });
        if (!turno.applica()) return;
        mostraRisposta(dettaglio.contatto, { rispondibile: contattoRispondibile(dettaglio), assegnato: dettaglio.assegnato });
        await mostraAssegnazione(dettaglio.contatto, { automatica, superato: turno.superato });
        if (turno.superato() || !conFuoco || !azioni.hidden) return;
        const avviso = perId('avviso-contatto-chiuso');
        const destinazione = avviso.hidden ? perId('titolo-esito') : avviso;
        destinazione.tabIndex = -1;
        destinazione.focus();
    };
}

/** Esiti dopo i quali il contatto non accetta più risposte da questa pagina: le azioni spariscono. */
const SENZA_RISPOSTA = [401, 403, 404, 409];

/**
 * I pulsanti della risposta li rende già la pagina: si collegano prima di rileggere il contatto, così un clic durante la
 * lettura, o dopo una lettura non riuscita, invia comunque la risposta. La prima lettura la fanno gli aggiornamenti
 * automatici.
 */
function collegaRisposta(contattoId, richiestaId, segui) {
    const percorso = '/api/contatti-disponibilita/' + encodeURIComponent(contattoId);
    const azioni = perId('sezione-azioni');
    const pulsanti = [...azioni.querySelectorAll('button')];
    const nuovoTurno = turni();
    for (const pulsante of pulsanti) {
        pulsante.addEventListener('click', async () => {
            if (pulsante.disabled) return;
            const turno = nuovoTurno();
            pulsanti.forEach(azione => { azione.disabled = true; });
            azioni.setAttribute('aria-busy', 'true');
            const fineAttesa = avviaAttesa(pulsante);
            perId('errore-contatto').hidden = true;
            try {
                const disponibile = pulsante.dataset.disponibile === 'true';
                const contatto = await api(percorso + '/risposta', {
                    method: 'POST', body: { disponibile }
                });
                if (turno.applica()) {
                    // La risposta è registrata: l'errore di una lettura partita prima non vale più.
                    perId('errore-contatto').hidden = true;
                    mostraRisposta(contatto, { spostaFocus: true });
                    await mostraAssegnazione(contatto, { superato: turno.superato });
                }
            } catch (causa) {
                if (turno.applica()) mostraErroreContatto(causa, azioni);
            } finally {
                azioni.removeAttribute('aria-busy');
                fineAttesa();
                pulsanti.forEach(azione => { azione.disabled = false; });
            }
        });
    }
    // Il contatto cambia con il ritiro; l'assegnazione arriva come cambiamento della pratica.
    const aggiorna = aggiornamentoContatto(percorso, azioni, pulsanti, nuovoTurno);
    const leggi = async () => {
        // Una risposta già in invio la mostra chi l'ha inviata.
        if (pulsanti.some(pulsante => pulsante.disabled)) return;
        const turno = nuovoTurno();
        try {
            // Misura, comune e destinatario li scrive la pagina; qui contano l'esito e se si può ancora rispondere.
            const dettaglio = await api(percorso);
            if (!turno.applica()) return;
            mostraRisposta(dettaglio.contatto, { rispondibile: contattoRispondibile(dettaglio), assegnato: dettaglio.assegnato });
            await mostraAssegnazione(dettaglio.contatto, { superato: turno.superato });
        } catch (causa) {
            // Un errore temporaneo lascia i pulsanti: riprovare è rispondere di nuovo.
            if (turno.applica()) mostraErroreContatto(causa, azioni);
        }
    };
    const letta = iscriviELeggi(segui, 'contatti', aggiorna, leggi, { id: contattoId });
    // Legge lo stesso contatto: ai riallineamenti pensa già l'iscrizione qui sopra.
    segui('richieste', aggiorna, { id: richiestaId, riallinea: false });
    return letta;
}

/** Errore di lettura o di invio: le azioni restano, salvo che il contatto non accetti più risposte da qui. */
function mostraErroreContatto(causa, azioni) {
    mostraErrore(causa, 'Il contatto non è disponibile.');
    if (SENZA_RISPOSTA.includes(causa.stato)) azioni.hidden = true;
}

/**
 * Storico dei contatti della richiesta; una rilettura non riuscita lascia quello mostrato e rilancia l'errore.
 * {@code automatica} marca la lettura come una di quelle che la pagina fa da sola (#441).
 */
async function caricaStorico(richiestaId, { rilettura = false, automatica = false } = {}) {
    const elenco = perId('storico-contatti');
    const modello = perId('modello-contatto');
    try {
        const { nomeMisura, contatti } = await api(
            '/banco/richieste/' + encodeURIComponent(richiestaId) + '/storico-contatti', { automatica });
        perId('misura-storico').textContent = nomeMisura;
        perId('misura-storico').hidden = false;
        elenco.replaceChildren(...contatti.map(contatto => {
            const riga = modello.content.cloneNode(true);
            riga.querySelector('[data-campo=erogatore]').textContent = contatto.erogatore;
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
    const { contattoId, richiestaId } = pagina.dataset;
    // Il passo indicato dal server si vede subito, prima della lettura del contatto.
    const passoIniziale = perId('fascia-contatto')?.dataset?.passo;
    if (contattoId && passoIniziale) disegnaPasso(passoIniziale);
    if (contattoId) return collegaRisposta(contattoId, richiestaId, segui);
    // Ogni contatto cambiato arriva al Banco come cambiamento della sua richiesta.
    return iscriviELeggi(segui, 'richieste',
        ({ automatica } = {}) => caricaStorico(richiestaId, { rilettura: true, automatica }),
        () => caricaStorico(richiestaId), { id: richiestaId });
}
