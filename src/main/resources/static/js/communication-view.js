import { indirizzoComunicazione } from './apertura-comunicazione.js';
import { el } from './dom.js';

const audiences = { TUTTE_LE_OPT: 'Tutte le OPT', GRUPPO_OPT: 'Gruppo di OPT',
    TUTTI_GLI_OPERATORI: 'Tutti gli operatori', GRUPPO_OPERATORI: 'Gruppo di operatori',
    GRUPPO_OPT_E_OPERATORI: 'OPT e operatori', TUTTI: 'Tutti' };

/**
 * Righe degli elenchi delle comunicazioni. Il titolo apre la pagina della comunicazione e copre tutta la riga; testo,
 * allegati, conferme e destinatari si leggono lì, non più dentro l'elenco.
 */
export function communicationRows(messages, { banco, formatDate }) {
    return messages.map(message => {
        const row = el('article', null, 'message-entry');
        row.setAttribute('role', 'listitem');
        row.setAttribute('data-comunicazione', message.id);
        const header = el('header', null, 'message-heading');
        const identity = el('div', null, 'message-identity');
        const title = el('h3');
        const link = el('a', message.titolo || 'Comunicazione senza oggetto', 'riga-apri');
        link.href = indirizzoComunicazione(message.id);
        title.append(link);
        // Il testo senza i segni della formattazione lo prepara il server; una risposta senza resta il testo intero.
        const preview = (message.anteprima ?? message.contenuto).replace(/\s+/g, ' ').trim();
        identity.append(title, el('span', preview, 'message-preview'));
        if (!banco) row.setAttribute('data-ricezione', message.confermataIl ? 'confermata' : 'da-confermare');
        const files = message.allegati.length ? el('span', String(message.allegati.length), 'message-files') : el('span');
        if (message.allegati.length) files.title = message.allegati.length === 1 ? '1 allegato' : message.allegati.length + ' allegati';
        // Al Banco serve sapere a chi è andata; a chi la riceve, se deve ancora confermarne la lettura.
        const status = banco
            ? el('span', audiences[message.destinatariTipo] || message.destinatariTipo, 'message-audience')
            : el('span', message.confermataIl ? 'Confermata' : 'Da confermare', 'status-label message-state');
        const time = el('time', formatDate(message.inviataIl), 'message-date');
        time.dateTime = message.inviataIl;
        header.append(identity, files, status, time);
        row.append(header);
        return row;
    });
}
