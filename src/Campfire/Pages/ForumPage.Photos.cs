using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;
using Microsoft.Win32;

namespace Campfire.Pages
{
    public partial class ForumPage
    {
        private readonly Dictionary<string, BitmapSource> _photos = new Dictionary<string, BitmapSource>();

        private static (string Full, string Thumb) PreparePhoto(string path)
        {
            using (var stream = File.OpenRead(path))
            {
                var frame = BitmapDecoder.Create(stream, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None).Frames[0];
                int side = Math.Max(frame.PixelWidth, frame.PixelHeight);
                if (side > 65535 || (long)frame.PixelWidth * frame.PixelHeight > 64000000) throw new InvalidDataException();
                int orientation = 1;
                if (frame.Metadata is BitmapMetadata metadata && metadata.ContainsQuery("/app1/ifd/{ushort=274}"))
                    orientation = Convert.ToInt32(metadata.GetQuery("/app1/ifd/{ushort=274}"));
                string Encode(int limit, int bytes)
                {
                    for (double scale = Math.Min(1, limit / (double)side); scale > 0; scale *= 0.75)
                    {
                        var transform = new TransformGroup();
                        transform.Children.Add(new ScaleTransform(scale, scale));
                        if (orientation >= 3 && orientation <= 8)
                            transform.Children.Add(new RotateTransform(orientation <= 4 ? 180 : orientation <= 6 ? 90 : -90));
                        if (orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7)
                            transform.Children.Add(new ScaleTransform(-1, 1));
                        var resized = new TransformedBitmap(frame, transform);
                        var clean = new FormatConvertedBitmap(resized, PixelFormats.Bgr24, null, 0);
                        for (int quality = 88; quality >= 48; quality -= 10)
                        {
                            using (var output = new MemoryStream())
                            {
                                var encoder = new JpegBitmapEncoder { QualityLevel = quality };
                                encoder.Frames.Add(BitmapFrame.Create(clean, null, null, null));
                                encoder.Save(output);
                                if (output.Length <= bytes) return Convert.ToBase64String(output.ToArray());
                            }
                        }
                    }
                    throw new InvalidDataException();
                }
                return (Encode(1600, 409600), Encode(320, 49152));
            }
        }

        private async void AddPhoto(object sender, RoutedEventArgs e)
        {
            if (_editing != null || !FriendService.PhotosEnabled) return;
            if (_draft.Photos.Length >= 4) { Motion.ShowMessage(LabNewProblem, Text.Get("Social.limit")); return; }
            var picker = new OpenFileDialog { Filter = "JPEG / PNG|*.jpg;*.jpeg;*.png" };
            if (picker.ShowDialog() != true) return;
            string draft = _draft.Id, user = _user;
            TxtBody.BtnPhotos.IsEnabled = BtnPublish.IsEnabled = false;
            try
            {
                string file = picker.FileName;
                var image = await Task.Run(() => PreparePhoto(file));
                if (_user != user || draft != _draft.Id) return;
                var result = await FriendService.UploadPhotoAsync(image.Full, image.Thumb);
                if (_user != user || draft != _draft.Id) return;
                if (result.Id == null) { Motion.ShowMessage(LabNewProblem, Problem(result.Error)); return; }
                _draft.Photos = _draft.Photos.Concat(new[] { result.Id }).ToArray();
                NoteEdit();
                RefreshPhotos();
            }
            catch (Exception ex) when (ex is IOException || ex is InvalidDataException || ex is ArgumentException ||
                ex is NotSupportedException || ex is UnauthorizedAccessException || ex is FormatException || ex is InvalidOperationException ||
                ex is System.Runtime.InteropServices.COMException || ex is OutOfMemoryException)
            {
                Motion.ShowMessage(LabNewProblem, Text.Get("Social.photo_error"));
            }
            finally { TxtBody.BtnPhotos.IsEnabled = BtnPublish.IsEnabled = true; }
        }

        private void RefreshPhotos()
        {
            TxtBody.BtnPhotos.Visibility = ShownWhen(FriendService.PhotosEnabled && _editing == null);
            DraftPhotos.Children.Clear();
            foreach (string id in _draft.Photos)
            {
                var tile = PhotoTile(id, 1, 96, 86);
                var remove = new Button { Content = Text.Get("Social.remove_photo"), VerticalAlignment = VerticalAlignment.Top,
                    HorizontalAlignment = HorizontalAlignment.Right, Style = (Style)FindResource("PclButton") };
                remove.Click += (s,e) =>
                {
                    _draft.Photos = _draft.Photos.Where(x => x != id).ToArray();
                    NoteEdit();
                    RefreshPhotos();
                };
                tile.Children.Add(remove);
                DraftPhotos.Children.Add(tile);
            }
        }

        private async Task<BitmapSource> LoadPhotoAsync(string id, bool thumb)
        {
            string account = _user;
            string key = account + "/" + id + "/" + thumb;
            if (_photos.TryGetValue(key, out var image)) return image;
            string data = await FriendService.ReadPhotoAsync(id, thumb);
            if (data == null || _user != account) return null;
            try
            {
                image = await Task.Run(() =>
                {
                    using (var input = new MemoryStream(Convert.FromBase64String(data)))
                    {
                        var photo = BitmapFrame.Create(input, BitmapCreateOptions.IgnoreColorProfile, BitmapCacheOption.OnLoad);
                        photo.Freeze();
                        return photo;
                    }
                });
            }
            catch (Exception e) when (e is IOException || e is NotSupportedException || e is FormatException || e is ArgumentException ||
                e is InvalidOperationException || e is System.Runtime.InteropServices.COMException) { return null; }
            if (_user != account) return null;
            if (_photos.Count >= 48 || (!thumb && _photos.Keys.Count(k => k.EndsWith("/False", StringComparison.Ordinal)) >= 3)) _photos.Clear();
            return _photos[key] = image;
        }

        private Grid PhotoTile(string id, int state, double width, double height)
        {
            var tile = new Grid { Width = width, Height = height, Margin = new Thickness(0, 6, 6, 0) };
            var photo = new Border { CornerRadius = new CornerRadius(6) };
            photo.SetResourceReference(Border.BackgroundProperty, "BrushTile");
            tile.Children.Add(photo);
            var note = Line(state == 0 ? "" : Text.Get(state == 1 ? "Social.review" : "Social.rejected"), 12, "Brush1");
            note.SetResourceReference(TextBlock.BackgroundProperty, "BrushCard");
            note.VerticalAlignment = VerticalAlignment.Bottom;
            note.Visibility = ShownWhen(state != 0);
            tile.Children.Add(note);
            tile.Loaded += async (s,e) =>
            {
                var bitmap = await LoadPhotoAsync(id, true);
                if (bitmap != null) photo.Background = new ImageBrush(bitmap) { Stretch = Stretch.UniformToFill };
                else { note.Text = Text.Get("Social.photo_failed"); note.Visibility = Visibility.Visible; }
            };
            return tile;
        }

        private void ShowPhotos(ForumPost post)
        {
            PostPhotos.Children.Clear();
            for (int i = 0; i < post.Photos.Count; i++)
            {
                int index = i;
                var item = post.Photos[i];
                bool single = post.Photos.Count == 1;
                var tile = PhotoTile(item.Id, item.State, single ? 360 : 166, single ? 220 : 166);
                tile.Cursor = Cursors.Hand;
                tile.MouseLeftButtonUp += (s,e) => ViewPhoto(post, index);
                if (!post.IsMine)
                    tile.MouseRightButtonUp += (s,e) => FriendsPage.ShowMenu(tile, PlacementMode.MousePoint,
                        new List<(string,bool,Action)> { (Text.Get("Social.report_photo"), true, async () =>
                        {
                            string error = await FriendService.ReportPhotoAsync(item.Id);
                            await Dialogs.Of(this).ShowDialogAsync(new DialogRequest { Title = Text.Get("Social.report_photo"),
                                Message = error == null ? Text.Get("Groups.Reported") : Problem(error), PrimaryText = Text.Get("App.Close") });
                        }) });
                PostPhotos.Children.Add(tile);
            }
        }

        private void ViewPhoto(ForumPost post, int index)
        {
            var image = new Image { Stretch = Stretch.Uniform };
            var close = new Button { Content = Text.Get("App.Close"), Margin = new Thickness(18), HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Top, Style = (Style)FindResource("PclButton") };
            var window = new Window { Owner = Window.GetWindow(this), WindowStyle = WindowStyle.None, WindowState = WindowState.Maximized,
                Content = new Grid { Children = { image, close } } };
            window.SetResourceReference(Window.BackgroundProperty, SystemColors.WindowTextBrushKey);
            close.Click += (s,e) => window.Close();
            async void Move(int step)
            {
                int next = index = Math.Max(0, Math.Min(index + step, post.Photos.Count - 1));
                image.Source = null;
                var source = await LoadPhotoAsync(post.Photos[next].Id, false);
                if (next == index) image.Source = source;
                if (source == null && next == index) close.Content = Text.Get("Social.photo_failed") + "  " + Text.Get("App.Close");
                else close.Content = Text.Get("App.Close");
            }
            window.KeyDown += (s,e) =>
            {
                if (e.Key == Key.Escape) window.Close();
                if (e.Key == Key.Left || e.Key == Key.Right) Move(e.Key == Key.Left ? -1 : 1);
            };
            window.MouseWheel += (s,e) => Move(e.Delta > 0 ? -1 : 1);
            double start = 0;
            image.MouseLeftButtonDown += (s,e) => start = e.GetPosition(window).X;
            image.MouseLeftButtonUp += (s,e) =>
            {
                double distance = e.GetPosition(window).X - start;
                if (Math.Abs(distance) > 50) Move(distance < 0 ? 1 : -1);
            };
            window.Loaded += (s,e) => Move(0);
            window.ShowDialog();
        }
    }
}
