using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Windows;
using System.Windows.Controls;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Localization;

namespace Campfire.Pages
{
    /// <summary>
    /// Runs the multiplayer checks and lists what each found. It starts when the page opens and stops when it closes.
    /// </summary>
    public partial class DiagnosticsPage : UserControl
    {
        private sealed class Row
        {
            public DiagCheck Check;
            public Grid Panel;
            public StateMark Mark;
            public TextBlock Title;
            public TextBlock Detail;
            public DiagState State;
        }

        private readonly List<Row> _rows = new List<Row>();
        private CancellationTokenSource _run;

        public DiagnosticsPage()
        {
            InitializeComponent();
            foreach (var check in Diagnostics.Checks)
                _rows.Add(CreateRow(check));

            Text.LanguageChanged += (sender, e) => RenderTitles();
            IsVisibleChanged += (sender, e) =>
            {
                // A page drawn while idle with hit testing off is not a visit.
                if (IsVisible && IsHitTestVisible)
                    LinkMotion.AtOnce(Start);
                else if (!IsVisible)
                    Stop();
            };
            RenderTitles();
        }

        private Row CreateRow(DiagCheck check)
        {
            var grid = new Grid { Margin = new Thickness(0, 6, 0, 6) };
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(120) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

            var mark = new StateMark { VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 2, 0, 0) };
            var title = new TextBlock { Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Top };
            var detail = new TextBlock { FontSize = 12, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 2, 0, 0) };
            detail.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray4");
            Grid.SetColumn(title, 1);
            Grid.SetColumn(detail, 2);
            grid.Children.Add(mark);
            grid.Children.Add(title);
            grid.Children.Add(detail);
            PanChecks.Children.Add(grid);

            var row = new Row { Check = check, Panel = grid, Mark = mark, Title = title, Detail = detail };
            SetState(row, DiagState.Pending, "");
            return row;
        }

        private void RenderTitles()
        {
            foreach (var row in _rows)
                row.Title.Text = Text.Get("Diag." + row.Check.Key);
        }

        private void BtnRun_Click(object sender, RoutedEventArgs e)
        {
            Start();
        }

        private void Stop()
        {
            _run?.Cancel();
            _run = null;
        }

        private async void Start()
        {
            Stop();
            var run = new CancellationTokenSource();
            _run = run;
            LinkMotion.SetButton(BtnRun, enabled: false);
            LinkMotion.SetOpen(HintResult, false);
            foreach (var row in _rows)
                SetState(row, DiagState.Pending, "");

            try
            {
                foreach (var row in _rows)
                {
                    SetState(row, DiagState.Running, "");
                    DiagResult result;
                    try
                    {
                        result = await row.Check.Run(run.Token);
                    }
                    catch (OperationCanceledException) when (run.IsCancellationRequested)
                    {
                        return;
                    }
                    catch (Exception ex) when (!(ex is OperationCanceledException))
                    {
                        LinkLog.Warn($"Diagnostic check {row.Check.Key} failed: {ex.Message}");
                        result = new DiagResult(DiagState.Info, Text.Get("Diag.Unknown"));
                    }
                    if (run != _run)
                        return;
                    SetState(row, result.State, result.Detail);
                }
                ShowSummary();
            }
            finally
            {
                if (run == _run)
                    LinkMotion.SetButton(BtnRun, enabled: true);
            }
        }

        private void ShowSummary()
        {
            int fails = _rows.Count(r => r.State == DiagState.Fail);
            int warns = _rows.Count(r => r.State == DiagState.Warn);
            LabResult.Text = fails > 0 ? Text.Format("Diag.Result.Fail", fails)
                : warns > 0 ? Text.Format("Diag.Result.Warn", warns)
                : Text.Get("Diag.Result.Ok");
            HintResult.Style = (Style)FindResource(fails > 0 || warns > 0 ? "PclHintOrange" : "PclHintGreen");
            LinkMotion.SetOpen(HintResult, true);
        }

        private void SetState(Row row, DiagState state, string detail)
        {
            row.State = state;
            row.Mark.State = MarkOf(state);
            LinkMotion.SetText(row.Title, row.Title.Text, state == DiagState.Pending ? "BrushGray4" : "Brush1");
            var shown = detail.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            if (row.Detail.Text == detail && row.Detail.Visibility == shown)
                return;
            LinkMotion.Resize(row.Panel, () => LinkMotion.Exchange(row.Detail, () =>
            {
                row.Detail.Text = detail;
                row.Detail.Visibility = shown;
            }));
        }

        private static MarkState MarkOf(DiagState state)
        {
            switch (state)
            {
                case DiagState.Running:
                    return MarkState.Running;
                case DiagState.Ok:
                    return MarkState.Done;
                case DiagState.Info:
                    return MarkState.Note;
                case DiagState.Warn:
                    return MarkState.Warning;
                case DiagState.Fail:
                    return MarkState.Failed;
                default:
                    return MarkState.Waiting;
            }
        }
    }
}
