package com.example.procrastinot.views;

import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.procrastinot.R;
import com.example.procrastinot.models.Usuario;
import com.example.procrastinot.repositories.UsuarioRepository;
import com.example.procrastinot.security.SesionManager;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/**
 * Muestra la pantalla inicial de Procrastinot.
 *
 * El botón Comenzar abre LoginActivity donde el usuario puede ingresar sus credenciales.
 */
public class BienvenidaActivity extends AppCompatActivity {

    /**
     * Carga el diseño de bienvenida, ajusta el espacio para las barras del sistema y configura el botón que abre el inicio de sesión.
     * Si la cuenta guardada sigue existiendo en SQLite, abre Principal.
     * Si no hay una sesión válida, el botón Comenzar abre el inicio de sesión.
     *
     * @param savedInstanceState Estado guardado por Android al recrear la pantalla, o null si no existe.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_bienvenida);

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

        Button btnComenzar = findViewById(R.id.btnComenzar);


        btnComenzar.setOnClickListener(view -> {

            Intent intent = new Intent(
                    BienvenidaActivity.this,
                    LoginActivity.class
            );

            startActivity(intent);
        });

        restaurarSesion(btnComenzar);

    }

    /**
     * Recupera el perfil local de la cuenta cuya sesión conserva Firebase.
     *
     * El UID autenticado determina qué perfil se utiliza en SQLite.
     * Si falta el perfil local, lo crea sin almacenar la contraseña.
     *
     * @param btnComenzar Botón que permite abrir el inicio de sesión.
     */
    private void restaurarSesion(Button btnComenzar) {
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseUser usuarioFirebase = auth.getCurrentUser();
        SesionManager sesion = new SesionManager(this);

        // Un ID local por sí solo no permite restaurar el acceso.
        if (usuarioFirebase == null) {
            sesion.cerrarSesion();
            return;
        }

        String uid = usuarioFirebase.getUid();
        String correo = usuarioFirebase.getEmail();
        String nombreFirebase = usuarioFirebase.getDisplayName();

        final String nombre = nombreFirebase == null || nombreFirebase.trim().isEmpty() ? "Usuario" : nombreFirebase.trim();

        btnComenzar.setEnabled(false);

        new Thread(() -> {
            UsuarioRepository repository = new UsuarioRepository(getApplicationContext());

            try {
                long usuarioId = repository.guardarPerfilFirebase(
                        uid, nombre, correo
                );

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    // Comprueba que la cuenta no cambió durante la consulta.
                    FirebaseUser actual = auth.getCurrentUser();

                    if (actual == null || !uid.equals(actual.getUid())) {
                        sesion.cerrarSesion();
                        btnComenzar.setEnabled(true);
                        return;
                    }

                    sesion.guardarSesion(usuarioId);

                    Intent intent = new Intent(
                            BienvenidaActivity.this,
                            PrincipalActivity.class
                    );

                    intent.putExtra("usuario_id", usuarioId);
                    intent.putExtra("usuario_nombre", nombre);

                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    );

                    startActivity(intent);
                    finish();
                });

            } catch (SQLiteException | IllegalArgumentException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    sesion.cerrarSesion();
                    btnComenzar.setEnabled(true);

                    Toast.makeText(BienvenidaActivity.this, "No se pudo recuperar el perfil local. Intenta iniciar sesión nuevamente.", Toast.LENGTH_LONG).show();
                });

            } finally {
                repository.cerrar();
            }
        }).start();
    }
}