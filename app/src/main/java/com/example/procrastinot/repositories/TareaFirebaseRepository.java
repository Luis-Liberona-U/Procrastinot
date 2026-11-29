package com.example.procrastinot.repositories;

import android.content.Context;

import com.example.procrastinot.models.Tarea;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Guarda la configuración de tareas en Firebase Realtime Database.
 *
 * Cada cuenta dispone de sus tareas en usuarios uid tareas.
 * La asociación con los identificadores locales se administra en SQLite.
 */
public class TareaFirebaseRepository {

    private final String firebaseUid;
    private final DatabaseReference tareas;

    /** Ejecuta las confirmaciones de SQLite fuera del hulo principal */
    private static final Executor CONFIRMACIONES = Executors.newSingleThreadExecutor();

    /**
     * Inicializa la referencia de tareas de la cuenta indicada.
     *
     * @param firebaseUid UID del propietario en Firebase Authentication.
     * @throws IllegalArgumentException Si el UID es null o está vacío.
     * @throws IllegalStateException Si la cuenta no coincide con la sesión.
     */
    public TareaFirebaseRepository(String firebaseUid) {
        if (firebaseUid == null || firebaseUid.trim().isEmpty()) {

            throw new IllegalArgumentException("El UID es obligatorio");
        }

        this.firebaseUid = firebaseUid;
        comprobarSesion();

        tareas = FirebaseDatabase.getInstance()
                .getReference("usuarios")
                .child(firebaseUid)
                .child("tareas");
    }

    /**
     * Genera un identificador sin guardar todavía la tarea en la nube.
     *
     * Debe guardarse en SQLite antes de enviar la tarea y reutilizarse en los siguientes intentos para evitar duplicados.
     *
     * @return Identificador generado por Firebase.
     * @throws IllegalStateException Si no hay una sesión coincidente o no se puede generar el identificador.
     */
    public String generarId() {
        comprobarSesion();

        String id = tareas.push().getKey();

        if (id == null) {

            throw new IllegalStateException("No se pudo generar el identificador de la tarea");
        }

        return id;
    }

    /**
     * Guarda o reemplaza la configuración remota de una tarea.
     *
     * No envía los identificadores numéricos de SQLite.
     * El resultado remoto se consulta mediante la Task devuelta.
     *
     * @param tarea Tarea con su identificador de Firebase asignado.
     * @return Operación asíncrona para observar el éxito o el fallo.
     * @throws IllegalArgumentException Si la tarea o su identificador remoto no son válidos.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public Task<Void> guardarTarea(Tarea tarea) {
        comprobarSesion();

        if (tarea == null || tarea.getFirebaseId() == null || tarea.getFirebaseId().trim().isEmpty()) {

            throw new IllegalArgumentException("La tarea necesita un identificador de Firebase");
        }

        Map<String, Object> datos = new HashMap<>();
        datos.put("nombre", tarea.getNombre());
        datos.put("descripcion", tarea.getDescripcion());
        datos.put("horaInicio", tarea.getHoraInicio());
        datos.put("minutoInicio", tarea.getMinutoInicio());
        datos.put("repeticion", tarea.getRepeticion());
        datos.put("fechaUnica", tarea.getFechaUnica());
        datos.put("duracionMinutos", tarea.getDuracionMinutos());
        datos.put("activa", tarea.isActiva());
        datos.put("eliminada", tarea.isEliminada());

        // Firebase recibe una lista en lugar del arreglo boolean[].
        List<Boolean> dias = new ArrayList<>();

        for (boolean seleccionado : tarea.getDias()) {
            dias.add(seleccionado);
        }

        datos.put("dias", dias);

        return tareas.child(tarea.getFirebaseId()).setValue(datos);
    }

    /**
     * Envía una tarea a Firebase y después confirma su estado en SQLite.
     *
     * Si el envío falla, conserva la marca pendiente.
     * Si los datos locales cambiaron durante el envío, también conserva la marca para enviar posteriormente la nueva configuración.
     *
     * @param context Contexto utilizado para acceder a SQLite.
     * @param tarea Copia de la tarea enviada; no debe modificarse mientras la operación esté en curso.
     * @return Operación que incluye el envío y la confirmación local.
     * @throws IllegalArgumentException Si la tarea o su ID no son válidos.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public Task<Void> guardarYConfirmar(Context context, Tarea tarea) {
        Context app = context.getApplicationContext();

        return guardarTarea(tarea).<Void>continueWith(
                CONFIRMACIONES,
                resultado -> {
                    if (!resultado.isSuccessful()) {
                        Exception error = resultado.getException();

                        if (error != null) {
                            throw error;
                        }

                        throw new IllegalStateException("No se pudo completar el envío");
                    }

                    TareaRepository repository = new TareaRepository(app);

                    try {
                        repository.confirmarEnvio(tarea);
                    } finally {
                        repository.cerrar();
                    }

                    return null;
                }
        );
    }


    /**
     * Comprueba que la sesión pertenece al propietario del repositorio.
     *
     * @throws IllegalStateException Si no hay una sesión coincidente.
     */
    private void comprobarSesion() {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();

        if (usuario == null || !firebaseUid.equals(usuario.getUid())) {

            throw new IllegalStateException("La cuenta no coincide con la sesión activa");
        }
    }

    /**
     * Reenvía los cambios locales pendientes de una cuenta.
     *
     * Incluye las tareas eliminadas lógicamente y reutiliza sus identificadores remotos para evitar duplicados.
     *
     * @param context Contexto utilizado para acceder a SQLite.
     * @param usuarioId Identificador local del propietario.
     * @return Operación que termina al completar los envíos y confirmaciones. Los fallos conservan las tareas pendientes.
     */
    public Task<Void> reenviarPendientes(Context context, long usuarioId) {
        Context app = context.getApplicationContext();

        return Tasks.call(CONFIRMACIONES, () -> {
            comprobarSesion();

            TareaRepository repository = new TareaRepository(app);

            try {
                List<Tarea> pendientes = repository.listarPendientes(usuarioId);

                List<Task<Void>> envios = new ArrayList<>();

                for (Tarea tarea : pendientes) {
                    comprobarSesion();

                    if (tarea.getFirebaseId() == null || tarea.getFirebaseId().trim().isEmpty()) {

                        String firebaseId = generarId();

                        if (!repository.asignarFirebaseId(
                                tarea.getId(), usuarioId, firebaseId
                        )) {
                            throw new IllegalStateException("No se pudo asociar una tarea pendiente");
                        }

                        tarea.setFirebaseId(firebaseId);
                    }

                    envios.add(guardarYConfirmar(app, tarea));
                }

                return envios;

            } finally {
                repository.cerrar();
            }
        }).onSuccessTask(envios -> Tasks.whenAll(envios));
    }

    /**
     * Escucha los cambios de las tareas de la cuenta.
     *
     * @param listener Receptor de los datos y errores de Firebase.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public void escucharCambios(ValueEventListener listener) {
        comprobarSesion();
        tareas.addValueEventListener(listener);
    }

    /**
     * Retira una escucha registrada previamente.
     *
     * @param listener Receptor que dejará de recibir cambios.
     */
    public void detenerEscucha(ValueEventListener listener) {
        if (listener != null) {
            tareas.removeEventListener(listener);
        }
    }

    /**
     * Convierte un nodo remoto en una tarea.
     *
     * El identificador remoto procede de la clave del nodo.
     * Los identificadores locales se asignan al guardar en SQLite.
     *
     * @param nodo Nodo que contiene la configuración de una tarea.
     * @return Tarea con los datos recibidos.
     * @throws IllegalArgumentException Si faltan campos obligatorios
     *         o los días no tienen el formato esperado.
     * @throws com.google.firebase.database.DatabaseException
     *         Si un campo tiene un tipo incompatible.
     */
    public Tarea convertirTarea(DataSnapshot nodo) {
        String nombre = nodo.child("nombre").getValue(String.class);
        String repeticion = nodo.child("repeticion").getValue(String.class);
        Integer hora = nodo.child("horaInicio").getValue(Integer.class);
        Integer minuto = nodo.child("minutoInicio").getValue(Integer.class);
        Integer duracion = nodo.child("duracionMinutos").getValue(Integer.class);
        Boolean activa = nodo.child("activa").getValue(Boolean.class);
        Boolean eliminada = nodo.child("eliminada").getValue(Boolean.class);

        if (nodo.getKey() == null
                || nombre == null || nombre.trim().isEmpty()
                || repeticion == null
                || hora == null || hora < 0 || hora > 23
                || minuto == null || minuto < 0 || minuto > 59
                || duracion == null || duracion <= 0
                || activa == null || eliminada == null) {
            throw new IllegalArgumentException(
                    "La tarea recibida contiene datos inválidos"
            );
        }

        Tarea tarea = new Tarea();
        tarea.setFirebaseId(nodo.getKey());
        tarea.setNombre(nombre);
        tarea.setDescripcion(nodo.child("descripcion").getValue(String.class));
        tarea.setRepeticion(repeticion);
        tarea.setHoraInicio(hora);
        tarea.setMinutoInicio(minuto);
        tarea.setDuracionMinutos(duracion);
        tarea.setActiva(activa);
        tarea.setEliminada(eliminada);
        tarea.setFechaUnica(nodo.child("fechaUnica").getValue(String.class));

        boolean[] dias = new boolean[7];

        // Lee las siete posiciones de la lista guardada en Firebase.
        for (int i = 0; i < dias.length; i++) {
            Boolean seleccionado = nodo.child("dias")
                    .child(String.valueOf(i))
                    .getValue(Boolean.class);

            if (seleccionado == null) {

                throw new IllegalArgumentException("La tarea recibida debe contener los siete días");
            }

            dias[i] = seleccionado;
        }

        tarea.setDias(dias);
        return tarea;
    }
}