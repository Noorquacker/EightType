package com.nqind.eighttype;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import com.nqind.eighttype.engine.SwipeKeyboard;
import com.nqind.eighttype.engine.SwipeKeyboard.ChangedWord;
import com.nqind.eighttype.engine.SwipeKeyboard.Rating;

/** The words that were learned or rated. What is written in the field at the top is looked for, and can be added. */
public final class WordsActivity extends Activity {
    private static final int EXPORT = 1, IMPORT = 2;

    private SwipeKeyboard keyboard;
    private EditText field;
    private ArrayAdapter<ChangedWord> words;
    private TextView add;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        keyboard = Learned.keyboard(this);
        int margin = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        field = new EditText(this);
        field.setHint(R.string.find_word);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);  // as it is typed
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                fill();
            }
        });
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        place.setMargins(margin, margin / 2, margin, 0);
        column.addView(field, place);
        add = new TextView(this);
        add.setTextSize(18);
        add.setPadding(margin, margin, margin, margin);
        add.setOnClickListener(v -> ask(field.getText().toString().trim()));
        column.addView(add);
        words = new ArrayAdapter<ChangedWord>(this, android.R.layout.simple_list_item_2, android.R.id.text1) {
            @Override
            public View getView(int position, View old, ViewGroup parent) {
                View view = super.getView(position, old, parent);
                ChangedWord word = getItem(position);
                ((TextView) view.findViewById(android.R.id.text1)).setText(word.text);
                ((TextView) view.findViewById(android.R.id.text2)).setText(KeyboardService.about(WordsActivity.this, word.status));
                return view;
            }
        };
        ListView list = new ListView(this);
        list.setAdapter(words);
        list.setOnItemClickListener((parent, view, position, id) -> ask(words.getItem(position).text));
        column.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(column);
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        String part = field.getText().toString().trim();
        words.setNotifyOnChange(false);
        words.clear();
        for (ChangedWord w : keyboard.changedWords()) if (w.text.toLowerCase().contains(part.toLowerCase())) words.add(w);
        words.notifyDataSetChanged();
        boolean word = !part.isEmpty() && !part.contains(" ");
        add.setVisibility(word || words.isEmpty() ? View.VISIBLE : View.GONE);
        add.setText(word ? part + ": " + KeyboardService.about(this, keyboard.wordStatus(part)) : getString(R.string.no_words));
        add.setClickable(word);
    }

    private void ask(String word) {
        String[] labels = {getString(R.string.learn, word), getString(R.string.more_often), getString(R.string.less_often), getString(R.string.favorite), getString(R.string.exile)};
        new AlertDialog.Builder(this).setTitle(word + ": " + KeyboardService.about(this, keyboard.wordStatus(word))).setItems(labels, (dialog, which) -> {
            keyboard.rateWord(Rating.values()[which], word);
            Learned.save(this);
            fill();
        }).show();
    }

    // Everything that was learned, as a file

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, EXPORT, Menu.NONE, R.string.export_words);
        menu.add(Menu.NONE, IMPORT, Menu.NONE, R.string.import_words);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        boolean export = item.getItemId() == EXPORT;
        if (!export && item.getItemId() != IMPORT) return super.onOptionsItemSelected(item);
        Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        if (export) intent.setType("text/plain").putExtra(Intent.EXTRA_TITLE, "learned-words.txt");
        startActivityForResult(intent, item.getItemId());
        return true;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        Uri file = data.getData();
        try {
            if (request == EXPORT) {
                try (OutputStream out = getContentResolver().openOutputStream(file)) {
                    out.write(keyboard.save());
                }
            } else {
                try (InputStream in = getContentResolver().openInputStream(file)) {
                    keyboard.load(Learned.readAll(in));
                }
                Learned.save(this);
            }
            Toast.makeText(this, R.string.done, Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, e.getLocalizedMessage(), Toast.LENGTH_LONG).show();
        }
        fill();
    }
}
