package edu.hitsz.application;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Binds rows; persistence and navigation stay in the Activity/DAO. */
public final class RankAdapter extends BaseAdapter {
    public interface Actions {
        void delete(JSONObject record, Runnable onDeleted);
        void upload(JSONObject record);
    }
    private final Context context;
    private final FlightPalette colors;
    private final Actions actions;
    private final List<JSONObject> records = new ArrayList<>();
    public RankAdapter(Context context, FlightPalette colors, Actions actions) {
        this.context = context;
        this.colors = colors;
        this.actions = actions;
    }
    public void replace(List<JSONObject> next) {
        records.clear();
        records.addAll(next);
        notifyDataSetChanged();
    }
    @Override public int getCount() { return records.size(); }
    @Override public JSONObject getItem(int position) { return records.get(position); }
    @Override public long getItemId(int position) { return position; }
    private static final class ViewHolder {
        TextView rank, name, time, score;
        Button delete;
    }
    @Override public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = FlightUi.dp(context, 8);
            row.setPadding(pad, pad, pad, pad);
            holder = new ViewHolder();
            holder.rank = FlightUi.bold(context, "", 20, colors.GOLD);
            row.addView(holder.rank, new LinearLayout.LayoutParams(FlightUi.dp(context, 42), -2));
            LinearLayout person = FlightUi.column(context);
            holder.name = FlightUi.bold(context, "", 15, colors.INK);
            holder.time = FlightUi.text(context, "", 10, colors.MUTED);
            person.addView(holder.name);
            person.addView(holder.time);
            row.addView(person, new LinearLayout.LayoutParams(0, -2, 1));
            holder.score = FlightUi.bold(context, "", 20, colors.CYAN);
            row.addView(holder.score);
            holder.delete = FlightUi.button(context, "×", false, () -> {});
            holder.delete.setFocusable(false);
            row.addView(holder.delete, new LinearLayout.LayoutParams(FlightUi.dp(context, 48), FlightUi.dp(context, 48)));
            row.setTag(holder);
            convertView = row;
        } else holder = (ViewHolder) convertView.getTag();
        JSONObject record = getItem(position);
        holder.rank.setText(String.valueOf(position + 1));
        holder.rank.setTextColor(position == 0 ? colors.GOLD : colors.MUTED);
        holder.name.setText(record.optString("name"));
        holder.time.setText(record.optString("time").replace('T', ' ').replace("Z", " UTC"));
        holder.score.setText(String.valueOf(record.optInt("score")));
        convertView.setBackground(FlightUi.touch(context,
                position == 0 ? colors.NAV_SELECTED : colors.CARD,
                position == 0 ? colors.GOLD : colors.LINE, 12));
        holder.delete.setVisibility(actions == null ? View.GONE : View.VISIBLE);
        holder.delete.setContentDescription("删除成绩：" + record.optString("name") + " " + record.optInt("score") + "分");
        holder.delete.setOnClickListener(v -> { if (actions != null) actions.delete(record, () -> { records.remove(record); notifyDataSetChanged(); }); });
        convertView.setOnClickListener(actions == null ? null : v -> actions.upload(record));
        return convertView;
    }
}
