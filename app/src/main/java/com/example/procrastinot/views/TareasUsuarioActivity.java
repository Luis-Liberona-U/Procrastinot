package com.example.procrastinot.views;

import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.procrastinot.R;
import com.example.procrastinot.adapters.ListaTareaAdapter;
import com.example.procrastinot.models.Tarea;
import com.example.procrastinot.repositories.TareaFirebaseRepository;
import com.example.procrastinot.repositories.TareaRepository;
import com.example.procrastinot.security.SesionManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.ValueEventListener;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseException;
import com.google.firebase.database.ValueEventListener;
/**
 * Muestra las tareas no eliminadas del usuario en la pantalla Mis tareas.
 *
 * Permite abrir el formulario de edición y solicitar la eliminación lógica de una tarea. La eliminación lógica la quita de la lista sin borrar sus registros del historial.
 */
public class TareasUsuarioActivity extends AppCompatActivity {

    private long usuarioId = -1;
    private ListaTareaAdapter adapter;

    /** Ejecuta las consultas y actualizaciones de SQLite fuera del hilo principal. */
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private TareaFirebaseRepository firebaseTareas;
    private ValueEventListener listenerTareas;

    /** Identifica la escucha vigente para descartar trabajos anteriores. */
    private volatile int versionEscucha = 0;


    /**
     * Carga el diseño, configura la lista y conecta las acciones de cada fila.
     *
     * Si no se recibe el ID del usuario, muestra "No se recibió el usuario. Inicia sesión nuevamente." y cierra la pantalla.
     *
     * @param savedInstanceState Estado guardado por Android al recrear la pantalla, o null si no existe.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_tareas_usuario);

        usuarioId = getIntent().getLongExtra("usuario_id", -1);

        if (usuarioId == -1) {
            Toast.makeText(this, "No se recibió el usuario. Inicia sesión nuevamente.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        RecyclerView rvTareas = findViewById(R.id.rvTareas);
        rvTareas.setLayoutManager(new LinearLayoutManager(this));

        adapter = new ListaTareaAdapter(
                new ListaTareaAdapter.AccionesTarea() {

                    @Override
                    public void editar(Tarea tarea) {
                        Intent intent = new Intent(
                                TareasUsuarioActivity.this,
                                EditarTareaActivity.class
                        );

                        intent.putExtra("usuario_id", usuarioId);
                        intent.putExtra("tarea_id", tarea.getId());

                        startActivity(intent);
                    }

                    @Override
                    public void eliminar(Tarea tarea) {
                        new MaterialAlertDialogBuilder(TareasUsuarioActivity.this)
                                .setTitle("Eliminar tarea")
                                .setMessage("¿Quieres eliminar \"" + tarea.getNombre() + "\"?" + "\nSu historial se conservará."
                                )
                                .setNegativeButton("Cancelar", null)
                                .setPositiveButton("Eliminar", (dialog, which) -> {
                                    eliminarTarea(tarea.getId());
                                })
                                .show();
                    }

                    @Override
                    public void cambiarActiva(Tarea tarea, boolean activa) {
                        cargarTareas();
                        Toast.makeText(TareasUsuarioActivity.this, "El cambio de estado aún está pendiente", Toast.LENGTH_SHORT).show();
                    }
                }
        );


        rvTareas.setAdapter(adapter);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main),
                (v, insets) -> {
                    Insets systemBars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                    );

                    v.setPadding(
                            systemBars.left,
                            systemBars.top,
                            systemBars.right,
                            systemBars.bottom
                    );

                    return insets;
                }
        );
    }

    /**
     * Recarga las tareas al entrar o volver a la pantalla.
     */
    @Override
    protected void onResume() {
        super.onResume();

        if (usuarioId != -1 && adapter != null) {
            cargarTareas();
            reenviarPendientes();
        }
    }

    /**
     * Consulta en segundo plano las tareas no eliminadas del usuario y actualiza la lista desde el hilo principal.
     *
     * Si no hay tareas, muestra "Todavia no tienes tareas creadas".
     * Si la consulta falla con una SQLiteException, muestra "No se pudieron cargar las tareas".
     */
    private void cargarTareas() {
        executor.execute(() -> {
            TareaRepository repository = new TareaRepository(getApplicationContext());

            try {
                List<Tarea> tareas = repository.listarPorUsuario(usuarioId);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    adapter.actualizarLista(tareas);

                    if (tareas.isEmpty()) {
                        Toast.makeText(TareasUsuarioActivity.this, "Todavia no tienes tareas creadas", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (SQLiteException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Toast.makeText(TareasUsuarioActivity.this, "No se pudieron cargar las tareas", Toast.LENGTH_LONG).show();
                });

            } finally {
                repository.cerrar();
            }
        });
    }

    /**
     * Elimina lógicamente una tarea en SQLite y solicita su envío a Firebase.
     *
     * Recupera la tarea antes de ocultarla para conservar sus datos y reutilizar su identificador remoto. Los registros históricos permanecen en SQLite.
     *
     * Si falla el envío, conserva la eliminación local.
     *
     * @param tareaId Identificador local de la tarea seleccionada.
     */
    private void eliminarTarea(long tareaId) {
        FirebaseUser cuenta = FirebaseAuth.getInstance().getCurrentUser();

        if (cuenta == null || new SesionManager(this).obtenerUsuarioId() != usuarioId) {

            Toast.makeText(this, "Inicia sesión nuevamente para eliminar la tarea", Toast.LENGTH_LONG).show();
            return;
        }

        final String firebaseUid = cuenta.getUid();

        executor.execute(() -> {
            TareaRepository repository =
                    new TareaRepository(getApplicationContext());

            boolean eliminadaLocalmente = false;

            try {
                TareaFirebaseRepository firebase = new TareaFirebaseRepository(firebaseUid);

                // Debe consultarse antes de eliminarla:
                // obtenerPorId solo devuelve tareas no eliminadas.
                Tarea tarea = repository.obtenerPorId(tareaId, usuarioId);

                if (tarea == null) {

                    mostrarResultadoEliminacion("La tarea ya no está disponible");
                    return;
                }

                // Asocia también las tareas creadas antes de integrar Firebase.
                if (tarea.getFirebaseId() == null || tarea.getFirebaseId().trim().isEmpty()) {

                    String firebaseId = firebase.generarId();

                    if (!repository.asignarFirebaseId(
                            tareaId, usuarioId, firebaseId
                    )) {
                        mostrarResultadoEliminacion("No se pudo preparar la eliminación");
                        return;
                    }

                    tarea.setFirebaseId(firebaseId);
                }

                boolean eliminada = repository.eliminarTarea(
                        tareaId,
                        usuarioId
                );

                if (!eliminada) {

                    mostrarResultadoEliminacion("No se pudo eliminar la tarea");
                    return;
                }

                eliminadaLocalmente = true;

                tarea.setEliminada(true);
                tarea.setActiva(false);

                firebase.guardarYConfirmar(getApplicationContext(), tarea).addOnFailureListener(error -> {

                            Toast.makeText(getApplicationContext(), "No se pudo completar la sincronización. Los cambios se conservaron en este dispositivo.", Toast.LENGTH_LONG).show();
                        });

                mostrarResultadoEliminacion("Tarea eliminada localmente y envío a Firebase solicitado");

            } catch (SQLiteException
                     | IllegalArgumentException
                     | IllegalStateException e) {

                mostrarResultadoEliminacion(
                        eliminadaLocalmente ? "Tarea eliminada localmente, pero no se pudo completar el envío a Firebase" : "No se pudo eliminar la tarea"
                );

            } finally {
                repository.cerrar();
            }
        });
    }

    /**
     * Muestra el resultado de la eliminación y recarga la lista.
     *
     * @param mensaje Texto que se mostrará al usuario.
     */
    private void mostrarResultadoEliminacion(String mensaje) {
        runOnUiThread(() -> {

            if (isFinishing() || isDestroyed()) {
                return;
            }

            Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show();

            cargarTareas();
        });
    }

    /**
     * Solicita el reenvío de los cambios pendientes de la sesión activa.
     *
     * Si falla, conserva los datos locales para un próximo intento.
     */
    private void reenviarPendientes() {
        FirebaseUser cuenta = FirebaseAuth.getInstance().getCurrentUser();

        if (cuenta == null || new SesionManager(this).obtenerUsuarioId() != usuarioId) {
            return;
        }

        try {
            TareaFirebaseRepository firebase = new TareaFirebaseRepository(cuenta.getUid());

            firebase.reenviarPendientes(getApplicationContext(), usuarioId)
                    .addOnSuccessListener(resultado -> {
                        if (!isFinishing() && !isDestroyed() && listenerTareas != null) {

                            iniciarEscucha();
                        }
                    })
                    .addOnFailureListener(error -> {

                        if (isFinishing() || isDestroyed()) {
                            return;
                        }

                        Toast.makeText(this, "Quedan cambios pendientes de sincronizar", Toast.LENGTH_SHORT).show();
                    });

        } catch (IllegalStateException e) {
            Toast.makeText(this, "Inicia sesión nuevamente para sincronizar", Toast.LENGTH_SHORT).show();
        }
    }

    /** Activa la recepción de tareas cuando la pantalla está visible. */
    @Override
    protected void onStart() {
        super.onStart();
        iniciarEscucha();
    }

    /**
     * Inicia una escucha para la cuenta activa.
     *
     * Guarda los datos recibidos en SQLite fuera del hilo principal.
     * Las tareas con cambios pendientes conservan su configuración local.
     */
    private void iniciarEscucha() {
        detenerEscucha();

        FirebaseUser cuenta = FirebaseAuth.getInstance().getCurrentUser();

        if (usuarioId <= 0 || adapter == null || cuenta == null || new SesionManager(this).obtenerUsuarioId() != usuarioId) {
            return;
        }

        final String uid = cuenta.getUid();
        final int version = versionEscucha;

        try {
            final TareaFirebaseRepository remoto = new TareaFirebaseRepository(uid);

            firebaseTareas = remoto;

            listenerTareas = new ValueEventListener() {
                @Override
                public void onDataChange(DataSnapshot snapshot) {
                    if (version != versionEscucha || isFinishing() || isDestroyed()) {
                        return;
                    }

                    executor.execute(() -> {
                        if (!escuchaVigente(version, uid)) {
                            return;
                        }

                        TareaRepository repository = new TareaRepository(getApplicationContext());

                        try {
                            for (DataSnapshot nodo : snapshot.getChildren()) {
                                if (!escuchaVigente(version, uid)) {
                                    return;
                                }

                                Tarea tarea = remoto.convertirTarea(nodo);

                                repository.guardarDesdeFirebase(usuarioId, tarea);
                            }

                            List<Tarea> tareas = repository.listarPorUsuario(usuarioId);

                            runOnUiThread(() -> {
                                if (escuchaVigente(version, uid) && !isFinishing() && !isDestroyed()) {
                                    adapter.actualizarLista(tareas);
                                }
                            });

                        } catch (SQLiteException | DatabaseException | IllegalArgumentException e) {

                            mostrarErrorRecepcion(version);

                        } finally {
                            repository.cerrar();
                        }
                    });
                }

                @Override
                public void onCancelled(DatabaseError error) {

                    mostrarErrorRecepcion(version);
                }
            };

            remoto.escucharCambios(listenerTareas);

        } catch (IllegalStateException e) {
            mostrarErrorRecepcion(version);
        }
    }

    /**
     * Comprueba que el trabajo pertenece a la escucha y cuenta actuales.
     *
     * @param version Versión capturada al iniciar la escucha.
     * @param uid UID de la cuenta que se está consultando.
     * @return true si la escucha y la sesión siguen vigentes.
     */
    private boolean escuchaVigente(int version, String uid) {
        FirebaseUser cuenta = FirebaseAuth.getInstance().getCurrentUser();

        return version == versionEscucha
                && cuenta != null
                && uid.equals(cuenta.getUid())
                && new SesionManager(getApplicationContext()).obtenerUsuarioId() == usuarioId;
    }

    /**
     * Comunica un fallo de recepción sin borrar las tareas locales.
     *
     * @param version Versión de la escucha que produjo el error.
     */
    private void mostrarErrorRecepcion(int version) {
        runOnUiThread(() -> {
            if (version != versionEscucha || isFinishing() || isDestroyed()) {
                return;
            }

            Toast.makeText(this, "No se pudieron actualizar las tareas desde Firebase", Toast.LENGTH_LONG).show();
        });
    }

    /** Retira la escucha e invalida los trabajos de recepción anteriores. */
    private void detenerEscucha() {
        versionEscucha++;

        if (firebaseTareas != null && listenerTareas != null) {

            firebaseTareas.detenerEscucha(listenerTareas);
        }

        listenerTareas = null;
        firebaseTareas = null;
    }

    /** Deja de recibir cambios al salir de la pantalla. */
    @Override
    protected void onStop() {
        detenerEscucha();
        super.onStop();
    }


    /**
     * Deja de aceptar nuevas operaciones al destruirse la pantalla.
     * Las operaciones ya enviadas al ejecutor pueden terminar.
     */
    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }
}