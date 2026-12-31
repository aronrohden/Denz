using System.Text.Json;
using Denz.Api.Sync;

namespace Denz.Api.Tests.Sync;

public sealed class SyncTypeRegistryTests
{
    [Fact]
    public void RegistersTheDeclaredTypes()
    {
        var types = SyncTypeRegistry.Load().Types.OrderBy(type => type.Code, StringComparer.Ordinal).ToArray();

        Assert.Equal(["equipment", "exercise", "exercise_equipment_option", "gym", "gym_equipment", "gym_plate", "machine_setting_note", "muscle_group", "program", "program_block", "program_day", "program_phase", "program_run", "program_session", "program_set", "schedule_decision", "user_preferences", "user_profile", "variation", "workout_exercise", "workout_log", "workout_set"], types.Select(type => type.Code));
        Assert.Equal([false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, true, true, false, false, false, false], types.Select(type => type.Singleton));
        Assert.Equal(
            ["name", "default_convention", "default_increment_kg", "show_in_name", "archived", "default_key"],
            types[0].Fields.Select(field => field.Name));
        Assert.Equal(
            ["movement", "variation_1_id", "variation_2_id", "also_known_as", "icon", "tracking_type", "primary_muscle_id", "secondary_muscle_id", "tertiary_muscle_id", "cooldown_seconds", "archived", "default_key"],
            types[1].Fields.Select(field => field.Name));
        Assert.Equal(
            ["exercise_id", "equipment_id", "convention", "position", "pb_min_reps", "pb_min_distance_m", "archived", "default_key"],
            types[2].Fields.Select(field => field.Name));
        Assert.Equal(["name", "everything_available", "plates_unlimited", "default_key"], types[3].Fields.Select(field => field.Name));
        Assert.Equal(
            ["gym_id", "equipment_id", "available", "range_from_kg", "range_to_kg", "range_step_kg", "bar_weight_kg"],
            types[4].Fields.Select(field => field.Name));
        Assert.Equal(["gym_id", "weight_kg", "pairs"], types[5].Fields.Select(field => field.Name));
        Assert.Equal(["name", "recovery_seconds", "archived", "default_key"], types[7].Fields.Select(field => field.Name));
        Assert.Equal(["name", "lifecycle", "credit_name", "default_key"], types[8].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "session_id", "position", "exercise_id", "option_id", "notes", "customised", "default_key"],
            types[9].Fields.Select(field => field.Name));
        Assert.Equal(["program_id", "phase_id", "position", "rest", "default_key"], types[10].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "position", "name", "length_kind", "repeat_count", "gap_days", "default_key"],
            types[11].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "start_day"],
            types[12].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "day_id", "position", "name", "time_of_day_minutes", "default_key"],
            types[13].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "block_id", "position", "kind", "reps", "weight_kg", "duration_seconds", "distance_m", "cooldown_seconds", "default_key"],
            types[14].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "run_id", "kind", "phase_id", "day_id", "session_id", "before_phase_id", "before_day_id", "iteration", "before_iteration", "target_day", "decided_day"],
            types[15].Fields.Select(field => field.Name));
        Assert.Equal(
            [new FieldSpec("weight_unit", FieldKind.Code, false), new FieldSpec("distance_unit", FieldKind.Code, false), new FieldSpec("pb_min_reps_default", FieldKind.Integer, false, Min: 1, Max: 50), new FieldSpec("recovery_mode", FieldKind.Code, false), new FieldSpec("cross_program_recovery", FieldKind.Boolean, false), new FieldSpec("show_default_exercises", FieldKind.Boolean, false), new FieldSpec("show_default_programs", FieldKind.Boolean, false), new FieldSpec("default_gym_id", FieldKind.Ref, true), new FieldSpec("auto_finish_inactivity", FieldKind.Boolean, false), new FieldSpec("auto_finish_inactivity_seconds", FieldKind.Real, false, Min: 1800, Max: 43200), new FieldSpec("auto_finish_midnight", FieldKind.Boolean, false), new FieldSpec("auto_finish_new_start", FieldKind.Boolean, false)],
            types[16].Fields);
        Assert.Equal([new FieldSpec("display_name", FieldKind.Text, true, MaxLength: 40)], types[17].Fields);
        Assert.Equal(["name", "archived", "default_key"], types[18].Fields.Select(field => field.Name));
        Assert.Equal(["exercise_id", "gym_id", "text"], types[6].Fields.Select(field => field.Name));
        Assert.Equal(
            ["workout_id", "position", "exercise_id", "option_id", "planned_option_id", "block_id", "tracking_type", "convention", "plan_note", "note"],
            types[19].Fields.Select(field => field.Name));
        Assert.Equal(
            ["program_id", "run_id", "phase_id", "day_id", "session_id", "iteration", "name", "program_name", "phase_name", "day_label", "started_at", "zone_id", "state", "finished_at", "auto_finish_reason", "review_pending", "review_count", "last_activity_at", "owner_install_id", "current_exercise_id", "gym_id", "gym_name", "note"],
            types[20].Fields.Select(field => field.Name));
        Assert.Equal(
            ["workout_id", "exercise_entry_id", "position", "kind", "status", "reps", "weight_kg", "duration_seconds", "distance_m", "target_reps", "target_weight_kg", "target_duration_seconds", "target_distance_m", "cooldown_seconds", "completed_at", "note"],
            types[21].Fields.Select(field => field.Name));
    }

    [Fact]
    public void VersionIgnoresLayoutAndOrderButNotContent()
    {
        const string one = """{"types":[{"code":"a","singleton":true,"fields":[{"name":"x","kind":"code","nullable":false},{"name":"y","kind":"code","nullable":false}]},{"code":"b","singleton":false,"fields":[]}]}""";
        const string reordered = """
            { "types": [
              { "fields": [], "singleton": false, "code": "b" },
              { "singleton": true, "code": "a", "fields": [
                { "nullable": false, "kind": "code", "name": "y" }, { "kind": "code", "name": "x", "nullable": false } ] } ] }
            """;

        var version = SyncTypeRegistry.Parse(one).Version;

        Assert.Matches("^[0-9a-f]{64}$", version);
        Assert.Equal(version, SyncTypeRegistry.Parse(reordered).Version);
        Assert.NotEqual(version, SyncTypeRegistry.Parse(one.Replace("\"singleton\":true", "\"singleton\":false")).Version);
    }

    [Theory]
    [InlineData("""{"code":"Bad","singleton":false,"fields":[]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"x","kind":"text","nullable":false}]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"x","kind":"text","nullable":false,"maxLength":2001}]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"x","kind":"code","nullable":false,"multiline":true}]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"seq","kind":"code","nullable":false}]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"x_changed_at","kind":"code","nullable":false}]}""")]
    [InlineData("""{"code":"a","singleton":false,"fields":[{"name":"x","kind":"code","nullable":false},{"name":"x","kind":"code","nullable":false}]}""")]
    public void RefusesAnUnusableDeclaration(string type) =>
        Assert.Throws<InvalidDataException>(() => SyncTypeRegistry.Parse($$"""{"types":[{{type}}]}"""));

    // Notes keep their line breaks; names and every other text stay on one line.
    [Fact]
    public void DeclaresOnlyTheNoteFieldsAsMultiline() =>
        Assert.Equal(
            ["machine_setting_note.text", "program_block.notes", "workout_exercise.note", "workout_exercise.plan_note", "workout_log.note", "workout_set.note"],
            SyncTypeRegistry.Load().Types
                .SelectMany(type => type.Fields.Where(field => field.Multiline).Select(field => $"{type.Code}.{field.Name}"))
                .Order(StringComparer.Ordinal));

    [Fact]
    public void RefusesUnknownDeclarationMembers() =>
        Assert.Throws<JsonException>(() =>
            SyncTypeRegistry.Parse("""{"types":[{"code":"a","singleton":false,"fields":[],"extra":1}]}"""));

    // Design D4: below 252 table properties, and no valid row can exceed the row limit.
    [Fact]
    public void EveryRegisteredTypeFitsTheStorageAndRowLimits()
    {
        Assert.All(SyncTypeRegistry.Load().Types, type =>
        {
            Assert.InRange(type.Fields.Count, 1, SyncTypeRegistry.MaxFields);
            // A code point takes at most 12 bytes, as two escaped surrogates.
            var worstCase = 256 + type.Fields.Sum(field => field.Name.Length + 64 + field.Kind switch
            {
                FieldKind.Text => 12 * field.MaxLength!.Value,
                _ => 64,
            });
            Assert.InRange(worstCase, 1, SyncValidator.MaxRowBytes);
        });
    }
}
