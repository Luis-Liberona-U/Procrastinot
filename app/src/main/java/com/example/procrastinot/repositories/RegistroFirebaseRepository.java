package com.example.procrastinot.repositories;

import android.content.Context;
import android.net.Uri;

import com.example.procrastinot.models.RegistroTarea;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Prepara la sincronización de realizaciones y sube sus fotografías.
 *
 * Conserva los archivos locales. Cada realización dispone de una carpeta remota propia dentro de la cuenta del usuario.
 */
public class RegistroFirebaseRepository {

    private final String firebaseUid;
    private final DatabaseReference registros;
    private final StorageReference fotos;

    /** Ejecuta la preparación de las subidas fuera del hilo principal. */
    private static final Executor SUBIDAS =
            Executors.newSingleThreadExecutor();

    /**
     * Inicializa las referencias de la cuenta indicada.
     *
     * @param firebaseUid UID del propietario en Firebase Authentication.
     * @throws IllegalArgumentException Si el UID es null o vacío.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public RegistroFirebaseRepository(String firebaseUid) {
        if (firebaseUid == null || firebaseUid.trim().isEmpty()) {
            throw new IllegalArgumentException("El UID es obligatorio");
        }

        this.firebaseUid = firebaseUid;
        comprobarSesion();

        registros = FirebaseDatabase.getInstance()
                .getReference("usuarios")
                .child(firebaseUid)
                .child("registros");

        fotos = FirebaseStorage.getInstance()
                .getReference()
                .child("usuarios")
                .child(firebaseUid)
                .child("registros");
    }

    /**
     * Genera un identificador sin escribir todavía en la base remota.
     *
     * Debe asociarse al registro en SQLite antes de subir las fotos.
     *
     * @return Identificador remoto de la realización.
     * @throws IllegalStateException Si la sesión no coincide o no puede generarse el identificador.
     */
    public String generarId() {
        comprobarSesion();

        String id = registros.push().getKey();

        if (id == null) {

            throw new IllegalStateException("No se pudo generar el identificador del registro");
        }

        return id;
    }

    /**
     * Sube una fotografía y obtiene su URL de descarga.
     *
     * Reutiliza el mismo destino al reintentar y conserva el archivo local.
     *
     * @param registroFirebaseId Identificador remoto de la realización.
     * @param tipo antes o despues.
     * @param ruta Ruta absoluta del archivo JPG local.
     * @return Operación asíncrona con la URL; comunica también los fallos.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public Task<String> subirFoto(
            String registroFirebaseId,
            String tipo,
            String ruta
    ) {
        comprobarSesion();

        if (registroFirebaseId == null
                || !registroFirebaseId.matches("[A-Za-z0-9_-]+")
                || (!"antes".equals(tipo) && !"despues".equals(tipo))
                || ruta == null || ruta.trim().isEmpty()) {
            return Tasks.forException(
                    new IllegalArgumentException("Los datos de la fotografía no son válidos")
            );
        }

        File archivo = new File(ruta);

        if (!archivo.isFile()
                || !archivo.canRead()
                || archivo.length() == 0) {
            return Tasks.forException(
                    new IllegalArgumentException("La fotografía local no está disponible")
            );
        }

        StorageReference destino = fotos
                .child(registroFirebaseId)
                .child(tipo + ".jpg");

        StorageMetadata metadata = new StorageMetadata.Builder()
                .setContentType("image/jpeg")
                .build();

        return destino.putFile(Uri.fromFile(archivo), metadata)
                .onSuccessTask(resultado -> {
                    comprobarSesion();
                    return destino.getDownloadUrl();
                })
                .onSuccessTask(uri -> Tasks.forResult(uri.toString()));
    }

    /**
     * Sube ambas fotografías y guarda una realización completada en Firebase.
     *
     * Conserva los archivos locales y utiliza el identificador remoto previamente asociado en SQLite.
     *
     * El tiempo registrado no cambia durante la subida.
     * Si falla alguna operación, la Task comunica el error.
     *
     * @param registro Realización completada con su identificador remoto.
     * @param tareaFirebaseId Identificador remoto de la tarea asociada.
     * @param nombreTarea Nombre utilizado para presentar el resultado.
     * @return Operación asíncrona que termina al guardar el resultado remoto.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public Task<Void> subirResultado(
            RegistroTarea registro,
            String tareaFirebaseId,
            String nombreTarea
    ) {
        comprobarSesion();

        if (registro == null
                || registro.getFirebaseId() == null
                || !registro.getFirebaseId().matches("[A-Za-z0-9_-]+")
                || tareaFirebaseId == null
                || !tareaFirebaseId.matches("[A-Za-z0-9_-]+")
                || !RegistroTarea.COMPLETADA.equals(registro.getEstado())
                || registro.getInicioReal() == null
                || registro.getFinReal() == null
                || registro.getFinReal() < registro.getInicioReal()) {

            return Tasks.forException(
                    new IllegalArgumentException("El resultado no está listo para sincronizar")
            );
        }

        // Captura los datos para que no cambien durante las operaciones.
        final String id = registro.getFirebaseId();
        final String rutaAntes = registro.getFotoAntes();
        final String rutaDespues = registro.getFotoDespues();
        final long inicioProgramado = registro.getInicioProgramado();
        final long inicioReal = registro.getInicioReal();
        final long finReal = registro.getFinReal();

        return Tasks.call(SUBIDAS, () -> {
            comprobarSesion();
            return null;

        }).onSuccessTask(SUBIDAS, resultado ->
                subirFoto(id, "antes", rutaAntes)

        ).onSuccessTask(SUBIDAS, urlAntes ->
                subirFoto(id, "despues", rutaDespues)
                        .onSuccessTask(SUBIDAS, urlDespues -> {
                            comprobarSesion();

                            Map<String, Object> datos = new HashMap<>();
                            datos.put("tareaFirebaseId", tareaFirebaseId);
                            datos.put("nombreTarea", nombreTarea);
                            datos.put("inicioProgramado", inicioProgramado);
                            datos.put("inicioReal", inicioReal);
                            datos.put("finReal", finReal);
                            datos.put("estado", RegistroTarea.COMPLETADA);
                            datos.put("fotoAntesUrl", urlAntes);
                            datos.put("fotoDespuesUrl", urlDespues);

                            return registros.child(id)
                                    .setValue(datos)
                                    .onSuccessTask(resultado -> {
                                        // Solo actualiza el modelo tras guardar
                                        // correctamente el resultado remoto.
                                        registro.setFotoAntesUrl(urlAntes);
                                        registro.setFotoDespuesUrl(urlDespues);

                                        return Tasks.<Void>forResult(null);
                                    });
                        })
        );
    }


    /**
     * Sube el resultado y después guarda las URL en SQLite.
     *
     * @param context Contexto utilizado para acceder a SQLite.
     * @param usuarioId Identificador local del propietario.
     * @param registro Registro completado con su identificador remoto.
     * @param tareaFirebaseId Identificador remoto de la tarea.
     * @param nombreTarea Nombre para presentar el resultado.
     * @return Operación que incluye la subida y confirmación local.
     */
    public Task<Void> subirYConfirmar(
            Context context,
            long usuarioId,
            RegistroTarea registro,
            String tareaFirebaseId,
            String nombreTarea
    ) {
        Context app = context.getApplicationContext();

        return subirResultado(registro, tareaFirebaseId, nombreTarea)
                .onSuccessTask(SUBIDAS, resultado -> {
                    comprobarSesion();

                    RegistroTareaRepository repository =
                            new RegistroTareaRepository(app);

                    try {
                        if (!repository.confirmarResultadoRemoto(
                                usuarioId, registro
                        )) {
                            throw new IllegalStateException("El resultado local cambió durante el envío");
                        }

                        return Tasks.<Void>forResult(null);

                    } finally {
                        repository.cerrar();
                    }
                });
    }


    /**
     * Comprueba que la sesión corresponde al propietario.
     *
     * @throws IllegalStateException Si no hay una sesión coincidente.
     */
    private void comprobarSesion() {

        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();

        if (usuario == null || !firebaseUid.equals(usuario.getUid())) {

            throw new IllegalStateException("La cuenta no coincide con la sesión activa");
        }
    }
}