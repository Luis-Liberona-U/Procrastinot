package com.example.procrastinot.views;

import android.Manifest;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteException;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.procrastinot.R;
import com.example.procrastinot.models.Tarea;
import com.example.procrastinot.notifications.RecordatorioScheduler;
import com.example.procrastinot.repositories.TareaFirebaseRepository;
import com.example.procrastinot.repositories.TareaRepository;
import com.example.procrastinot.security.SesionManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Muestra el formulario para crear una tarea del usuario actual.
 *
 * Permite ingresar sus datos, elegir una hora de inicio y configurar la repetición. Valida el formulario y llama a el guardado en SQLite a TareaRepository.
 */
public class CrearTareaActivity extends AppCompatActivity {

    // El valor -1 indica que todavía no se ha confirmado una hora.
    private int horaInicio = -1;
    private int minutoInicio = -1;
    private long usuarioId;

    private EditText edtNombreTarea;
    private EditText edtDescripcionTarea;
    private EditText edtDuracion;
    private Button btnGuardarTarea;

    /** Ejecuta el guardado en SQLite fuera del hilo principal. */
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    /** Selección confirmada de días, ordenada de lunes a domingo. */
    private final String[] nombresDias = {
            "Lunes",
            "Martes",
            "Miércoles",
            "Jueves",
            "Viernes",
            "Sábado",
            "Domingo"
    };

    /** Selección confirmada de días, ordenada de lunes a domingo. */
    private boolean[] diasSeleccionados = new boolean[7];

    private int repeticionAnterior = R.id.rbUnaVez;
    private boolean selectorDiasAbierto = false;


    /**
     * Carga el formulario y configura el guardado, el reloj y la repetición.
     *
     * Si falta el ID del usuario, muestra "No se recibió el usuario. Inicia sesión nuevamente." y cierra la pantalla.
     *
     * @param savedInstanceState Estado guardado por Android, o null si no existe.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_crear_tarea);

        usuarioId = getIntent().getLongExtra("usuario_id", -1);

        if (usuarioId == -1) {
            Toast.makeText(this, "No se recibió el usuario. Inicia sesión nuevamente.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        edtNombreTarea = findViewById(R.id.edtNombreTarea);
        edtDescripcionTarea = findViewById(R.id.edtDescripcionTarea);
        edtDuracion = findViewById(R.id.edtDuracion);
        btnGuardarTarea = findViewById(R.id.btnGuardarTarea);

        btnGuardarTarea.setOnClickListener(v -> guardarTarea());

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),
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

        // SELECTOR DE HORA
        Button btnHoraInicio = findViewById(R.id.btnHoraInicio);

        btnHoraInicio.setOnClickListener(v -> {
            // Las 08:00 son solo el valor inicial del reloj.
            // La hora de la tarea se asigna cuando el usuario confirma.
            MaterialTimePicker reloj = new MaterialTimePicker.Builder()
                    .setTitleText("Hora de inicio")
                    .setTimeFormat(TimeFormat.CLOCK_24H)
                    .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                    .setHour(horaInicio == -1 ? 8 : horaInicio)
                    .setMinute(minutoInicio == -1 ? 0 : minutoInicio)
                    .build();

            reloj.addOnPositiveButtonClickListener(view -> {
                horaInicio = reloj.getHour();
                minutoInicio = reloj.getMinute();

                btnHoraInicio.setText(
                        String.format(
                                Locale.getDefault(),
                                "%02d:%02d",
                                horaInicio,
                                minutoInicio
                        )
                );
            });

            reloj.show(
                    getSupportFragmentManager(),
                    "RELOJ_INICIO"
            );
        });

        // REPETICIÓN
        RadioGroup rgRepeticion = findViewById(R.id.rgRepeticion);
        RadioButton rbPersonalizar = findViewById(R.id.rbElegirDias);

        rgRepeticion.check(R.id.rbUnaVez);

        rgRepeticion.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.rbElegirDias) {
                mostrarSelectorDias(group);
            } else {
                repeticionAnterior = checkedId;
            }
        });

        // Permite volver a abrir Personalizar si ya está seleccionado.
        rbPersonalizar.setOnClickListener(v ->
                mostrarSelectorDias(rgRepeticion)
        );
        pedirPermisoNotificaciones();
    }

    /**
     * Abre el diálogo de selección de días para la repetición personalizada.
     *
     * Si intenta aceptar sin marcar ningún día, muestra "Selecciona al menos un día" y mantiene abierto el diálogo.
     *
     * @param grupo Grupo de opciones de repetición del formulario.
     */
    private void mostrarSelectorDias(RadioGroup grupo) {
        if (selectorDiasAbierto) {
            return;
        }

        selectorDiasAbierto = true;

        boolean[] seleccionTemporal = diasSeleccionados.clone();

        AlertDialog dialogo = new MaterialAlertDialogBuilder(this)
                .setTitle("Repetir los días")
                .setMultiChoiceItems(
                        nombresDias,
                        seleccionTemporal,
                        (dialog, posicion, seleccionado) ->
                                seleccionTemporal[posicion] = seleccionado
                )
                .setPositiveButton("Aceptar", null)
                .setNegativeButton("Cancelar", (dialog, which) ->
                        grupo.check(repeticionAnterior)
                )
                .create();

        dialogo.setOnCancelListener(dialog ->
                grupo.check(repeticionAnterior)
        );

        dialogo.setOnDismissListener(dialog ->
                selectorDiasAbierto = false
        );

        dialogo.setOnShowListener(dialog -> {
            dialogo.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {
                        boolean haySeleccion = false;

                        for (boolean seleccionado : seleccionTemporal) {
                            if (seleccionado) {
                                haySeleccion = true;
                                break;
                            }
                        }

                        if (!haySeleccion) {
                            Toast.makeText(this, "Selecciona al menos un día", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        diasSeleccionados = seleccionTemporal.clone();
                        repeticionAnterior = R.id.rbElegirDias;

                        actualizarTextoPersonalizar();
                        dialogo.dismiss();
                    });
        });

        dialogo.show();
    }

    /** Muestra los días confirmados en el texto de la opción Personalizar. */
    private void actualizarTextoPersonalizar() {
        StringBuilder resumen = new StringBuilder();

        for (int i = 0; i < nombresDias.length; i++) {
            if (diasSeleccionados[i]) {
                if (resumen.length() > 0) {
                    resumen.append(", ");
                }

                resumen.append(nombresDias[i]);
            }
        }

        RadioButton rbPersonalizar = findViewById(R.id.rbElegirDias);
        rbPersonalizar.setText("Personalizar: " + resumen);
    }

    /**
     * Válida el formulario y guarda la tarea en SQLite.
     *
     * Después programa su recordatorio, asocia un identificador remoto y solicita el envío asíncrono a Firebase Realtime Database.
     * Si falla el envío, conserva la tarea local.
     *
     * Los campos inválidos se indican mediante setError o Toast.
     * El formulario se cierra cuando la tarea ya está guardada localmente.
     */
    private void guardarTarea() {
        String nombre = edtNombreTarea.getText().toString().trim();
        String descripcion = edtDescripcionTarea.getText().toString().trim();
        String textoDuracion = edtDuracion.getText().toString().trim();

        if (nombre.isEmpty()) {
            edtNombreTarea.setError("Ingresa el nombre de la tarea");
            edtNombreTarea.requestFocus();
            return;
        }

        if (horaInicio == -1 || minutoInicio == -1) {
            Toast.makeText(this, "Selecciona la hora de inicio", Toast.LENGTH_SHORT).show();
            return;
        }

        int duracion;

        try {
            duracion = Integer.parseInt(textoDuracion);
        } catch (NumberFormatException e) {
            edtDuracion.setError("Ingresa una duración válida en minutos");
            edtDuracion.requestFocus();
            return;
        }

        if (duracion <= 0) {
            edtDuracion.setError("La duración debe ser mayor que cero");
            edtDuracion.requestFocus();
            return;
        }

        RadioGroup grupo = findViewById(R.id.rgRepeticion);
        int opcion = grupo.getCheckedRadioButtonId();

        String repeticion;
        String fechaUnica = null;
        boolean[] dias = new boolean[7];

        if (opcion == R.id.rbUnaVez) {
            repeticion = "UNA_VEZ";
            fechaUnica = calcularFechaUnica();

        } else if (opcion == R.id.rbTodosLosDias) {
            repeticion = "DIARIA";

        } else if (opcion == R.id.rbLunesaAViernes) {
            repeticion = "DIAS_SEMANA";

            for (int i = 0; i < 5; i++) {
                dias[i] = true;
            }

        } else if (opcion == R.id.rbElegirDias) {
            repeticion = "DIAS_SEMANA";
            dias = diasSeleccionados.clone();

            boolean hayDia = false;

            for (boolean seleccionado : dias) {
                if (seleccionado) {
                    hayDia = true;
                    break;
                }
            }

            if (!hayDia) {
                Toast.makeText(this, "Selecciona al menos un día", Toast.LENGTH_SHORT).show();
                return;
            }

        } else {
            Toast.makeText(this, "Selecciona una opción de repetición", Toast.LENGTH_SHORT).show();

            return;
        }

        // Captura los valores del formulario para el guardado en segundo plano.
        final String repeticionGuardar = repeticion;
        final String fechaGuardar = fechaUnica;
        final boolean[] diasGuardar = dias.clone();
        final int horaGuardar = horaInicio;
        final int minutoGuardar = minutoInicio;

        FirebaseUser cuenta = FirebaseAuth.getInstance().getCurrentUser();

        if (cuenta == null || new SesionManager(this).obtenerUsuarioId() != usuarioId) {

            Toast.makeText(this, "Inicia sesión nuevamente para guardar la tarea", Toast.LENGTH_LONG).show();
            return;
        }

        final String firebaseUid = cuenta.getUid();

        btnGuardarTarea.setEnabled(false);

        executor.execute(() -> {
            TareaRepository repository = new TareaRepository(getApplicationContext());

            boolean guardadaLocalmente = false;

            try {
                TareaFirebaseRepository firebase = new TareaFirebaseRepository(firebaseUid);

                long tareaId = repository.crearTarea(
                        usuarioId,
                        nombre,
                        descripcion,
                        horaGuardar,
                        minutoGuardar,
                        repeticionGuardar,
                        fechaGuardar,
                        duracion,
                        diasGuardar
                );

                if (tareaId <= 0) {
                    mostrarResultadoGuardado("No se pudo guardar la tarea", false);
                    return;
                }

                guardadaLocalmente = true;

                // Los recordatorios siguen funcionando con el ID local.
                boolean programado;

                try {
                    programado = RecordatorioScheduler.programarProxima(
                            getApplicationContext(),
                            usuarioId,
                            tareaId,
                            repeticionGuardar,
                            fechaGuardar,
                            horaGuardar,
                            minutoGuardar,
                            diasGuardar
                    );
                } catch (SecurityException | IllegalArgumentException e) {
                    programado = false;
                }

                // Guarda primero la asociación local y después envía a Firebase.
                String firebaseId = firebase.generarId();

                if (!repository.asignarFirebaseId(
                        tareaId, usuarioId, firebaseId
                )) {
                    mostrarResultadoGuardado("Tarea guardada localmente, pero no se pudo asociar a Firebase", true);
                    return;
                }

                Tarea tarea = repository.obtenerPorId(tareaId, usuarioId);

                if (tarea == null) {
                    mostrarResultadoGuardado("Tarea guardada localmente, pero no se pudo preparar el envío", true);
                    return;
                }

                // El envío es asíncrono: no bloquea el formulario sin conexión.
                firebase.guardarYConfirmar(getApplicationContext(), tarea).addOnFailureListener(error -> {

                            Toast.makeText(getApplicationContext(), "No se pudo completar la sincronización. Los cambios se conservaron en este dispositivo.", Toast.LENGTH_LONG).show();
                        });

                mostrarResultadoGuardado(
                        programado ? "Tarea guardada localmente y envío a Firebase solicitado" : "Tarea guardada y envío solicitado, pero no se pudo programar el aviso",true
                );

            } catch (SQLiteException
                     | IllegalArgumentException
                     | IllegalStateException e) {

                mostrarResultadoGuardado(
                        guardadaLocalmente ? "Tarea guardada localmente, pero no se pudo completar el envío a Firebase" : "No se pudo guardar la tarea",
                        guardadaLocalmente
                );

            } finally {
                repository.cerrar();
            }
        });
    }

    /**
     * Calcula la fecha de una tarea que se realizará una sola vez.
     *
     * Usa el día de hoy si la hora elegida todavía es futura. Si esa hora ya llegó o pasó, usa el día siguiente.
     *
     * @return Fecha local en formato yyyy-MM-dd.
     */
    private String calcularFechaUnica() {
        Calendar ahora = Calendar.getInstance();
        Calendar inicio = (Calendar) ahora.clone();

        inicio.set(Calendar.HOUR_OF_DAY, horaInicio);
        inicio.set(Calendar.MINUTE, minutoInicio);
        inicio.set(Calendar.SECOND, 0);
        inicio.set(Calendar.MILLISECOND, 0);

        if (!inicio.after(ahora)) {
            inicio.add(Calendar.DAY_OF_MONTH, 1);
        }

        SimpleDateFormat formato = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        return formato.format(inicio.getTime());
    }

    /**
     * Habilita el botón y muestra el resultado del guardado en el hilo principal.
     * Si la tarea se guardó, cierra el formulario, si falló, permite reintentar.
     *
     * @param mensaje Texto que se mostrará al usuario.
     * @param guardada true si la tarea se guardó correctamente.
     */
    private void mostrarResultadoGuardado(
            String mensaje,
            boolean guardada
    ) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }

            btnGuardarTarea.setEnabled(true);

            Toast.makeText(CrearTareaActivity.this, mensaje, Toast.LENGTH_SHORT).show();

            if (guardada) {
                finish();
            }
        });
    }


    /** Recibe la respuesta a la solicitud de permiso para mostrar notificaciones. */
    private final ActivityResultLauncher<String> permisoNotificaciones = registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    concedido -> {
                        if (!concedido) {Toast.makeText(this, "Puedes guardar tareas, pero no recibirás avisos", Toast.LENGTH_SHORT).show();}
                    }
            );

    /** Solicita el permiso de notificaciones en Android 13 o superior si todavía no está concedido. */
    private void pedirPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            permisoNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }
    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }
}