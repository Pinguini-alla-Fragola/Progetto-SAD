package it.unina.picus.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Notifiche di PICUS sul telefono. Crea il canale «Notifiche di PICUS», che l'utente può regolare dalle impostazioni
 * di Android, e dice alla pagina se l'app è stata costruita con Firebase: senza google-services.json il plugin delle
 * notifiche push non può registrarsi, e la pagina non ci prova.
 */
@CapacitorPlugin(name = "NotifichePicus")
public class NotifichePicus extends Plugin {

    /** Canale degli avvisi: lo stesso nome lo usa il server nei messaggi di Firebase. */
    static final String CANALE = "notifiche";

    @Override
    public void load() {
        creaCanale(getContext());
    }

    /** {@code firebase}: vero se l'app può ricevere notifiche push. */
    @PluginMethod
    public void stato(PluginCall call) {
        JSObject risposta = new JSObject();
        risposta.put("firebase", conFirebase(getContext()));
        call.resolve(risposta);
    }

    /** Il plugin google-services aggiunge la risorsa google_app_id solo se ha trovato google-services.json. */
    static boolean conFirebase(Context contesto) {
        return contesto.getResources().getIdentifier("google_app_id", "string", contesto.getPackageName()) != 0;
    }

    static void creaCanale(Context contesto) {
        NotificationChannel canale = new NotificationChannel(CANALE,
                contesto.getString(R.string.canale_notifiche), NotificationManager.IMPORTANCE_HIGH);
        canale.setDescription(contesto.getString(R.string.canale_notifiche_descrizione));
        NotificationManager gestore = contesto.getSystemService(NotificationManager.class);
        if (gestore != null) {
            gestore.createNotificationChannel(canale);
        }
    }
}
