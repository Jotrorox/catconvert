import BackgroundTasks
import Shared

/// Keeps a conversion running after the user leaves the app, for as long as iOS 26 and newer allow. The system shows
/// its progress meanwhile. Without this, for example on older versions, the app gets half a minute.
final class ContinuedWork: LongWork {
    static let shared = ContinuedWork()

    /// The BGContinuedProcessingTask, once the system has started it.
    private var task: BGTask?
    private var identifier: String?

    func start(title: String, subtitle: String) {
        end()
        guard #available(iOS 26.0, *), let bundle = Bundle.main.bundleIdentifier else { return }
        // Info.plist allows everything that starts like this. A handler can only be registered once for each name.
        let identifier = "\(bundle).convert.\(UUID().uuidString)"
        let isRegistered = BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: .main) { task in
            self.begin(task)
        }
        guard isRegistered else { return }
        self.identifier = identifier
        let request = BGContinuedProcessingTaskRequest(identifier: identifier, title: title, subtitle: subtitle)
        // The conversion has already started, so there is nothing to wait for.
        request.strategy = .fail
        try? BGTaskScheduler.shared.submit(request)
    }

    private func begin(_ task: BGTask) {
        // The conversion may have been faster than the system.
        guard task.identifier == identifier else { return task.setTaskCompleted(success: true) }
        self.task = task
        // The conversion pauses with the app then, and goes on when the user comes back.
        task.expirationHandler = { DispatchQueue.main.async { self.finish(task, success: false) } }
        if #available(iOS 26.0, *), let task = task as? BGContinuedProcessingTask {
            task.progress.totalUnitCount = 1000
        }
    }

    func report(progress: Double) {
        DispatchQueue.main.async {
            guard #available(iOS 26.0, *), let task = self.task as? BGContinuedProcessingTask else { return }
            task.progress.completedUnitCount = Int64(progress * 1000)
        }
    }

    func end() {
        identifier = nil
        if let task { finish(task, success: true) }
    }

    private func finish(_ task: BGTask, success: Bool) {
        guard task === self.task else { return }
        self.task = nil
        task.setTaskCompleted(success: success)
    }
}
