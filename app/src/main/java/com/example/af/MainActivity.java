package com.example.af;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final int PERM_LOCATION = 1001;

    private FusedLocationProviderClient fusedClient;
    private double currentLat = 0, currentLon = 0;
    private boolean hasLocation = false;

    private TextView tvLocation;
    private Button btnGetLocation, btnSearch;
    private Spinner spinnerCategory;
    private ProgressBar progressBar;
    private LinearLayout llResults, llSaved;

    private DB db;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final String[] categories   = {"Farmacia", "Hospital", "Escola", "Restaurante", "Praca", "Mercado"};
    private final String[] ovKeys       = {"amenity",  "amenity",  "amenity","amenity",      "leisure","shop"};
    private final String[] ovValues     = {"pharmacy", "hospital", "school", "restaurant",   "park",   "supermarket"};
    private final String[] saveCats     = {"Saude",    "Saude",    "Estudo", "Alimentacao",  "Lazer",  "Compras"};
    private final String[] editCats     = {"Estudo", "Saude", "Lazer", "Alimentacao", "Compras", "Outros"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        db          = new DB(this);
        fusedClient = LocationServices.getFusedLocationProviderClient(this);

        tvLocation      = findViewById(R.id.tvLocation);
        btnGetLocation  = findViewById(R.id.btnGetLocation);
        btnSearch       = findViewById(R.id.btnSearch);
        spinnerCategory = findViewById(R.id.spinnerCategory);
        progressBar     = findViewById(R.id.progressBar);
        llResults       = findViewById(R.id.llResults);
        llSaved         = findViewById(R.id.llSaved);

        ArrayAdapter<String> catAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, categories);
        catAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerCategory.setAdapter(catAdapter);

        btnGetLocation.setOnClickListener(v -> requestLocation());
        btnSearch.setOnClickListener(v -> searchNearby());

        loadSavedPlaces();
    }

    // ─── LOCALIZACAO ─────────────────────────────────────────────────────────

    private void requestLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                 Manifest.permission.ACCESS_COARSE_LOCATION},
                    PERM_LOCATION);
            return;
        }
        tvLocation.setText("Obtendo localizacao...");
        btnGetLocation.setEnabled(false);

        fusedClient.getLastLocation().addOnSuccessListener(this, loc -> {
            if (loc != null) {
                onLocationObtained(loc);
            } else {
                LocationRequest req = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000)
                        .setMaxUpdates(1)
                        .setWaitForAccurateLocation(false)
                        .build();
                try {
                    fusedClient.requestLocationUpdates(req, new LocationCallback() {
                        @Override
                        public void onLocationResult(LocationResult result) {
                            fusedClient.removeLocationUpdates(this);
                            Location fresh = result.getLastLocation();
                            if (fresh != null) {
                                onLocationObtained(fresh);
                            } else {
                                mainHandler.post(() -> {
                                    tvLocation.setText("Nao foi possivel obter localizacao. Verifique o GPS.");
                                    btnGetLocation.setEnabled(true);
                                });
                            }
                        }
                    }, Looper.getMainLooper());
                } catch (SecurityException e) {
                    tvLocation.setText("Permissao negada.");
                    btnGetLocation.setEnabled(true);
                }
            }
        }).addOnFailureListener(e -> {
            tvLocation.setText("Erro ao acessar GPS: " + e.getMessage());
            btnGetLocation.setEnabled(true);
        });
    }

    private void onLocationObtained(Location loc) {
        currentLat = loc.getLatitude();
        currentLon = loc.getLongitude();
        hasLocation = true;
        btnGetLocation.setEnabled(true);
        tvLocation.setText(String.format("Lat: %.6f\nLon: %.6f\nBuscando endereco...", currentLat, currentLon));
        fetchAddress(currentLat, currentLon);
    }

    private void fetchAddress(double lat, double lon) {
        new Thread(() -> {
            try {
                String urlStr = "https://nominatim.openstreetmap.org/reverse?format=json&lat=" + lat + "&lon=" + lon;
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestProperty("User-Agent", "AF-Mobile-GPS/1.0 (android)");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONObject json = new JSONObject(sb.toString());
                String display = json.optString("display_name", "");
                String shortAddr = display.isEmpty() ? "Endereco nao disponivel" : shortenAddress(display);
                mainHandler.post(() ->
                    tvLocation.setText(String.format("Lat: %.6f  Lon: %.6f\n%s", lat, lon, shortAddr)));
            } catch (Exception e) {
                mainHandler.post(() ->
                    tvLocation.setText(String.format("Lat: %.6f  Lon: %.6f\nEndereco indisponivel", lat, lon)));
            }
        }).start();
    }

    private String shortenAddress(String full) {
        String[] parts = full.split(",");
        if (parts.length >= 3) {
            return parts[0].trim() + ", " + parts[1].trim() + " - " + parts[parts.length - 3].trim();
        }
        return full.length() > 80 ? full.substring(0, 80) + "..." : full;
    }

    // ─── BUSCA OVERPASS API ───────────────────────────────────────────────────

    private void searchNearby() {
        if (!hasLocation) {
            Toast.makeText(this, "Obtenha a localizacao primeiro!", Toast.LENGTH_SHORT).show();
            return;
        }
        int idx = spinnerCategory.getSelectedItemPosition();
        String key      = ovKeys[idx];
        String value    = ovValues[idx];
        String catName  = categories[idx];

        progressBar.setVisibility(View.VISIBLE);
        btnSearch.setEnabled(false);
        llResults.removeAllViews();
        addEmptyMsg(llResults, "Buscando " + catName + " proximos...");

        new Thread(() -> {
            try {
                String query = "[out:json][timeout:25];"
                        + "(node[\"" + key + "\"=\"" + value + "\"](around:2000," + currentLat + "," + currentLon + ");"
                        + "way[\"" + key + "\"=\"" + value + "\"](around:2000," + currentLat + "," + currentLon + "););"
                        + "out center;";
                String encoded = URLEncoder.encode(query, "UTF-8");
                String urlStr = "https://overpass-api.de/api/interpreter?data=" + encoded;

                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestProperty("User-Agent", "AF-Mobile-GPS/1.0 (android)");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(35000);

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject json     = new JSONObject(sb.toString());
                JSONArray elements  = json.getJSONArray("elements");

                List<String[]> results = new ArrayList<>();
                for (int i = 0; i < elements.length() && results.size() < 25; i++) {
                    JSONObject el   = elements.getJSONObject(i);
                    JSONObject tags = el.optJSONObject("tags");
                    String name     = tags != null ? tags.optString("name", "").trim() : "";
                    if (name.isEmpty()) continue;

                    double elat, elon;
                    if ("node".equals(el.optString("type"))) {
                        elat = el.optDouble("lat", 0);
                        elon = el.optDouble("lon", 0);
                    } else {
                        JSONObject center = el.optJSONObject("center");
                        if (center == null) continue;
                        elat = center.optDouble("lat", 0);
                        elon = center.optDouble("lon", 0);
                    }
                    if (elat == 0 && elon == 0) continue;

                    float[] dist = new float[1];
                    Location.distanceBetween(currentLat, currentLon, elat, elon, dist);
                    int meters = (int) dist[0];
                    String distStr = meters >= 1000
                            ? String.format("%.1f km", meters / 1000.0)
                            : meters + " m";

                    results.add(new String[]{name, catName, String.valueOf(elat), String.valueOf(elon), distStr});
                }

                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnSearch.setEnabled(true);
                    llResults.removeAllViews();
                    if (results.isEmpty()) {
                        addEmptyMsg(llResults, "Nenhum local encontrado na area de 2 km.");
                    } else {
                        for (String[] r : results) {
                            addResultItem(r[0], r[1], r[2], r[3], r[4], idx);
                        }
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnSearch.setEnabled(true);
                    llResults.removeAllViews();
                    addEmptyMsg(llResults, "Erro na busca: " + e.getMessage()
                            + "\nVerifique a conexao com a internet.");
                });
            }
        }).start();
    }

    // ─── ITENS DA LISTA DE RESULTADOS ────────────────────────────────────────

    private void addResultItem(String name, String type, String latStr, String lonStr, String dist, int catIdx) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(12, 14, 12, 10);
        item.setBackgroundColor(Color.parseColor("#F9FBE7"));

        TextView tvName = new TextView(this);
        tvName.setText(name);
        tvName.setTextSize(14);
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setTextColor(Color.parseColor("#1A237E"));
        item.addView(tvName);

        TextView tvInfo = new TextView(this);
        double latD = Double.parseDouble(latStr);
        double lonD = Double.parseDouble(lonStr);
        tvInfo.setText(type + "   Distancia: " + dist
                + "\nLat: " + String.format("%.5f", latD) + "  Lon: " + String.format("%.5f", lonD));
        tvInfo.setTextSize(12);
        tvInfo.setTextColor(Color.DKGRAY);
        item.addView(tvInfo);

        Button btnSave = new Button(this);
        btnSave.setText("Salvar este local");
        btnSave.setTextSize(11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 6;
        btnSave.setLayoutParams(lp);
        btnSave.setOnClickListener(v -> showSaveDialog(name, latD, lonD, type, saveCats[catIdx]));
        item.addView(btnSave);

        llResults.addView(item);
        llResults.addView(makeDivider());
    }

    // ─── SALVAR LOCAL ─────────────────────────────────────────────────────────

    private void showSaveDialog(String name, double lat, double lon, String type, String defaultCat) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 16);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Local: " + name);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setTextColor(Color.parseColor("#1565C0"));
        layout.addView(tvTitle);

        TextView tvNote = new TextView(this);
        tvNote.setText("\nObservacao pessoal:");
        tvNote.setTextSize(13);
        layout.addView(tvNote);

        EditText etNote = new EditText(this);
        etNote.setHint("Ex: Farmacia com precos bons...");
        etNote.setLines(2);
        etNote.setMaxLines(3);
        layout.addView(etNote);

        TextView tvCat = new TextView(this);
        tvCat.setText("\nCategoria:");
        tvCat.setTextSize(13);
        layout.addView(tvCat);

        Spinner spinCat = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, editCats);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinCat.setAdapter(adapter);
        for (int i = 0; i < editCats.length; i++) {
            if (editCats[i].equalsIgnoreCase(defaultCat)) { spinCat.setSelection(i); break; }
        }
        layout.addView(spinCat);

        new AlertDialog.Builder(this)
                .setTitle("Salvar Local")
                .setView(layout)
                .setPositiveButton("Salvar", (d, w) -> {
                    String note = etNote.getText().toString().trim();
                    String cat  = editCats[spinCat.getSelectedItemPosition()];
                    savePlace(name, lat, lon, type, note, cat);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void savePlace(String name, double lat, double lon, String type, String note, String cat) {
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        cv.put("lat", lat);
        cv.put("lon", lon);
        cv.put("type", type);
        cv.put("note", note);
        cv.put("category", cat);
        db.getWritableDatabase().insert(DB.TABLE, null, cv);
        Toast.makeText(this, "Local salvo com sucesso!", Toast.LENGTH_SHORT).show();
        loadSavedPlaces();
    }

    // ─── LOCAIS SALVOS ────────────────────────────────────────────────────────

    private void loadSavedPlaces() {
        llSaved.removeAllViews();
        Cursor cursor = db.getReadableDatabase()
                .query(DB.TABLE, null, null, null, null, null, "id DESC");
        if (!cursor.moveToFirst()) {
            addEmptyMsg(llSaved, "Nenhum local salvo ainda.\nSalve locais da busca acima.");
            cursor.close();
            return;
        }
        do {
            long   id       = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
            String sName    = cursor.getString(cursor.getColumnIndexOrThrow("name"));
            double sLat     = cursor.getDouble(cursor.getColumnIndexOrThrow("lat"));
            double sLon     = cursor.getDouble(cursor.getColumnIndexOrThrow("lon"));
            String sType    = cursor.getString(cursor.getColumnIndexOrThrow("type"));
            String sNote    = cursor.getString(cursor.getColumnIndexOrThrow("note"));
            String sCat     = cursor.getString(cursor.getColumnIndexOrThrow("category"));
            addSavedItem(id, sName, sLat, sLon, sType, sNote, sCat);
        } while (cursor.moveToNext());
        cursor.close();
    }

    private void addSavedItem(long id, String name, double lat, double lon,
                               String type, String note, String cat) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(12, 14, 12, 10);
        item.setBackgroundColor(Color.parseColor("#E8F5E9"));

        TextView tvName = new TextView(this);
        tvName.setText(name);
        tvName.setTextSize(14);
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setTextColor(Color.parseColor("#1B5E20"));
        item.addView(tvName);

        TextView tvInfo = new TextView(this);
        tvInfo.setText("[" + cat + "] " + type
                + "\nLat: " + String.format("%.5f", lat)
                + "  Lon: " + String.format("%.5f", lon));
        tvInfo.setTextSize(12);
        tvInfo.setTextColor(Color.DKGRAY);
        item.addView(tvInfo);

        if (note != null && !note.isEmpty()) {
            TextView tvNote = new TextView(this);
            tvNote.setText("Obs: " + note);
            tvNote.setTextSize(12);
            tvNote.setTextColor(Color.parseColor("#5D4037"));
            item.addView(tvNote);
        }

        item.setOnClickListener(v -> showEditDialog(id, name, lat, lon, type, note, cat));
        item.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("Excluir Local")
                    .setMessage("Deseja excluir \"" + name + "\"?")
                    .setPositiveButton("Excluir", (d, w) -> {
                        db.getWritableDatabase()
                                .delete(DB.TABLE, "id=?", new String[]{String.valueOf(id)});
                        Toast.makeText(this, "Local excluido.", Toast.LENGTH_SHORT).show();
                        loadSavedPlaces();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            return true;
        });

        llSaved.addView(item);
        llSaved.addView(makeDivider());
    }

    // ─── EDITAR LOCAL SALVO ───────────────────────────────────────────────────

    private void showEditDialog(long id, String name, double lat, double lon,
                                 String type, String currentNote, String currentCat) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 16);

        TextView tvInfo = new TextView(this);
        tvInfo.setText(name + "\nTipo: " + type
                + "\nLat: " + String.format("%.5f", lat)
                + "  Lon: " + String.format("%.5f", lon));
        tvInfo.setTextSize(13);
        tvInfo.setTextColor(Color.parseColor("#1565C0"));
        layout.addView(tvInfo);

        TextView tvNote = new TextView(this);
        tvNote.setText("\nObservacao:");
        tvNote.setTextSize(13);
        layout.addView(tvNote);

        EditText etNote = new EditText(this);
        etNote.setText(currentNote != null ? currentNote : "");
        etNote.setLines(2);
        etNote.setMaxLines(3);
        layout.addView(etNote);

        TextView tvCat = new TextView(this);
        tvCat.setText("\nCategoria:");
        tvCat.setTextSize(13);
        layout.addView(tvCat);

        Spinner spinCat = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, editCats);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinCat.setAdapter(adapter);
        for (int i = 0; i < editCats.length; i++) {
            if (editCats[i].equalsIgnoreCase(currentCat)) { spinCat.setSelection(i); break; }
        }
        layout.addView(spinCat);

        new AlertDialog.Builder(this)
                .setTitle("Editar Local")
                .setView(layout)
                .setPositiveButton("Salvar", (d, w) -> {
                    ContentValues cv = new ContentValues();
                    cv.put("note", etNote.getText().toString().trim());
                    cv.put("category", editCats[spinCat.getSelectedItemPosition()]);
                    db.getWritableDatabase().update(DB.TABLE, cv, "id=?", new String[]{String.valueOf(id)});
                    Toast.makeText(this, "Atualizado!", Toast.LENGTH_SHORT).show();
                    loadSavedPlaces();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ─── PERMISSOES ──────────────────────────────────────────────────────────

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERM_LOCATION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                requestLocation();
            } else {
                tvLocation.setText("Permissao de localizacao negada.\n"
                        + "Va em Configuracoes > Aplicativos > AF > Permissoes para habilitar.");
                Toast.makeText(this,
                        "Sem permissao de localizacao o app nao funciona.", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ─── HELPERS ─────────────────────────────────────────────────────────────

    private void addEmptyMsg(LinearLayout container, String msg) {
        TextView tv = new TextView(this);
        tv.setText(msg);
        tv.setTextSize(13);
        tv.setTextColor(Color.GRAY);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(16, 20, 16, 20);
        container.addView(tv);
    }

    private View makeDivider() {
        View divider = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = 4;
        lp.bottomMargin = 4;
        divider.setLayoutParams(lp);
        divider.setBackgroundColor(Color.LTGRAY);
        return divider;
    }

    // ─── BANCO DE DADOS (SQLite) ──────────────────────────────────────────────

    static class DB extends SQLiteOpenHelper {
        static final String TABLE = "places";

        DB(Context ctx) {
            super(ctx, "af_lugares.db", null, 1);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + TABLE + " ("
                    + "id       INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name     TEXT,"
                    + "lat      REAL,"
                    + "lon      REAL,"
                    + "type     TEXT,"
                    + "note     TEXT,"
                    + "category TEXT"
                    + ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE);
            onCreate(db);
        }
    }
}
