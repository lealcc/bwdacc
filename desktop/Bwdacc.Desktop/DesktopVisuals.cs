using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media;
using System.Windows.Shapes;

namespace Bwdacc.Desktop;

internal static class DesktopVisuals
{
    internal static void Navigation(Button button, string title, string geometry)
    {
        var row = new StackPanel { Orientation = Orientation.Horizontal };
        var icon = new Path { Data = Geometry.Parse(geometry), Width = 15, Height = 15, Stretch = Stretch.Uniform, StrokeThickness = 1.6, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, Margin = new(0, 0, 7, 0) };
        icon.SetBinding(Shape.StrokeProperty, new Binding("Foreground") { Source = button });
        row.Children.Add(icon); row.Children.Add(new TextBlock { Text = title, FontFamily = (FontFamily)Application.Current.FindResource("TitleFont"), FontSize = 12, VerticalAlignment = VerticalAlignment.Center });
        button.Content = row; button.HorizontalContentAlignment = HorizontalAlignment.Center; button.BorderBrush = Brushes.Transparent; button.Padding = new(3, 4, 3, 4);
        System.Windows.Automation.AutomationProperties.SetName(button, title);
    }
    internal static Border Step(string number, string title, string detail)
    {
        var grid = new Grid(); grid.ColumnDefinitions.Add(new() { Width = new(34) }); grid.ColumnDefinitions.Add(new());
        var marker = new Border { Background = new SolidColorBrush(Color.FromRgb(43, 44, 48)), CornerRadius = new(16), Width = 26, Height = 26, VerticalAlignment = VerticalAlignment.Top, Child = new TextBlock { Text = number, Foreground = Brushes.White, FontFamily = (FontFamily)Application.Current.FindResource("TitleFont"), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center } };
        grid.Children.Add(marker); var words = new StackPanel(); Grid.SetColumn(words, 1);
        words.Children.Add(new TextBlock { Text = title, FontFamily = (FontFamily)Application.Current.FindResource("TitleFont"), FontSize = 14, Foreground = Brushes.White, Margin = new(0, 0, 0, 5) });
        words.Children.Add(new TextBlock { Text = detail, FontSize = 12, Foreground = (Brush)Application.Current.FindResource("Muted") });grid.Children.Add(words);
        return new Border { Child = grid, Margin = new(0, 4, 0, 6) };
    }
}
