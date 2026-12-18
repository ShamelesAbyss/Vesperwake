# Optional WSI retirement experiment

This source is not linked into the existing WSI laboratory or the game. It
makes no driver support, teardown speed or physical performance claim.
Existing opt-in proof/production code remains unchanged.

Current preview uses Vulkan 1.0, KHR surface/swapchain and a serialized queue.
Its normal retirement relies on device-idle and pending acquire waits. That is
not positive display engine retirement. Do not route host or emulated
qualification through a fallback and claim native teardown was verified.

A future distinct preview should probe and request KHR physical-device
properties2, KHR surface-capabilities2 and EXT surface maintenance 1 before
instance creation. Then resolve the enabled KHR features2 entry point, probe
the chosen device and feature bit, and deliberately include EXT swapchain
maintenance 1 + enabled feature in device creation. The helper's Vulkan 1.0
extension path does not silently promote an instance, loader or device. If a
driver advertises only the promoted KHR spellings, this EXT-only action
declines; adding an explicit KHR tuple is a separate validation step.

For that isolated device, use explicit present fences per presented image
and track immutable generation ownership until all relevant work is done. Arm
the helper only with an unsignaled, unused fence for the exact current
swapchain image; track whether vkQueuePresentKHR could enqueue. WSI surface
lost and out of date are not evidence no waits were enqueued. Any uncertain
tracking or API failure quarantines, including if the fence may not signal.
A stable acquire/present proof is still not the timestamp at which the frame
appeared to the user.

Before retirement stop acquisitions/submissions, account for any outstanding
acquisition, and freeze an exactly complete inventory of previous present
fences and the last outstanding render fence. For the current single queue,
the last submit fence is adequate for ordered render work only under unchanged
submission semantics; independent queues need their own positive proofs. Do
not reset referenced fences or recycle storage until proof is complete. Never
force-release a still-acquired image or assume vkDeviceWaitIdle covers it.
Only retireable admits destruction; the owner must retain quarantined native
handles and block a new session instead of silently replacing them. Use a
single owner and fixed generation budget across folds/resume. There are no
blocking waits in this slice. Each round only checks the bounded list of fence
statuses and memoizes signalled fences. An external owner still needs a
monotonic deadline across scheduled rounds, watchdog protection for stuck
driver calls and stop-on-ambiguity policy. This is not a wall-time guarantee.

Run the C++17 host test with Vulkan headers and UBSan. Actual adapter
qualification needs Vulkan validation, deliberately delayed/missing fences,
normal present, out-of-date/surface-lost/minimized, process no more than the
configured generation limit, Android callback ordering, and genuine physical
no-ADB proof. Do not enable the experiment for stock builds.

- [EXT swapchain maintenance 1](https://docs.vulkan.org/refpages/latest/refpages/source/VK_EXT_swapchain_maintenance1.html)
- [EXT surface maintenance 1](https://docs.vulkan.org/refpages/latest/refpages/source/VK_EXT_surface_maintenance1.html)
- [vkQueuePresentKHR](https://docs.vulkan.org/refpages/latest/refpages/source/vkQueuePresentKHR.html)
- [Khronos swapchain retirement example](https://docs.vulkan.org/samples/latest/samples/api/swapchain_recreation/README.html)
