#include "player.hpp"
#include "service.hpp"
#include "updater.hpp"

#include <QGuiApplication>
#include <QFileInfo>
#include <QUrl>
#include <QCommandLineParser>
#include <QIcon>
#include <QPalette>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickWindow>
#include <QQuickStyle>
#include <QStyleHints>
#include <QSurfaceFormat>

int main(int argc, char **argv) {
    QQuickWindow::setGraphicsApi(QSGRendererInterface::OpenGL);
    QQuickStyle::setStyle("Basic");
    QGuiApplication app(argc, argv);
    app.setApplicationName("AnixQ");
    app.setWindowIcon(QIcon(":/anixq.png"));
    app.setOrganizationName("QMods");
    app.setApplicationVersion(ANIXQ_VERSION);
    app.styleHints()->setColorScheme(Qt::ColorScheme::Dark);
    QPalette palette;
    palette.setColor(QPalette::Window, QColor("#18181b"));
    palette.setColor(QPalette::Base, QColor("#18181b"));
    palette.setColor(QPalette::Button, QColor("#252328"));
    palette.setColor(QPalette::Mid, QColor("#423947"));
    palette.setColor(QPalette::Dark, QColor("#bdb4c4"));
    palette.setColor(QPalette::PlaceholderText, QColor("#ada6b3"));
    palette.setColor(QPalette::WindowText, QColor("#ffffff"));
    palette.setColor(QPalette::ButtonText, QColor("#ffffff"));
    palette.setColor(QPalette::Text, QColor("#ffffff"));
    palette.setColor(QPalette::Highlight, QColor("#ff4d7a"));
    palette.setColor(QPalette::HighlightedText, QColor("#101015"));
    app.setPalette(palette);
    qmlRegisterType<Player>("AnixQ.Native", 1, 0, "Video");
    QCommandLineParser cli;
    cli.addHelpOption();
    cli.addVersionOption();
    cli.addPositionalArgument("video", "Открыть локальный видеофайл.", "[video]");
    cli.process(app);
    Service service;
    Updater updater;
    CoverNetwork covers;
    QQmlApplicationEngine engine;
    engine.setNetworkAccessManagerFactory(&covers);
    engine.rootContext()->setContextProperty("nativeService", &service);
    engine.rootContext()->setContextProperty("appVersion", app.applicationVersion());
    engine.rootContext()->setContextProperty("appUpdater", &updater);
    if (!cli.positionalArguments().isEmpty()) {
        engine.setInitialProperties({{"initialVideo", QUrl::fromLocalFile(QFileInfo(cli.positionalArguments().first()).absoluteFilePath())}});
    }
    engine.loadFromModule("AnixQ.Desktop", "Main");
    if (engine.rootObjects().isEmpty()) return 1;
    return app.exec();
}
