# SPDX-License-Identifier: Apache-2.0
"""Host-only Vulkan oracle. pip install vulkan."""
import statistics
import time

import vulkan as v

def dispatch(stack, code, route):
    size = len(route[0][0])
    instance = v.vkCreateInstance(v.VkInstanceCreateInfo(), None)
    stack.callback(v.vkDestroyInstance, instance, None)
    physical, family = next((p, i) for p in v.vkEnumeratePhysicalDevices(instance)
                            for i, q in enumerate(v.vkGetPhysicalDeviceQueueFamilyProperties(p))
                            if q.queueCount and q.queueFlags & v.VK_QUEUE_COMPUTE_BIT)
    print(v.vkGetPhysicalDeviceProperties(physical).deviceName)
    queue_info = v.VkDeviceQueueCreateInfo(queueFamilyIndex=family, queueCount=1, pQueuePriorities=[1.0])
    device = v.vkCreateDevice(physical, v.VkDeviceCreateInfo(pQueueCreateInfos=[queue_info]), None)
    stack.callback(v.vkDestroyDevice, device, None)
    queue = v.vkGetDeviceQueue(device, family, 0)

    def create(kind, **kwargs):
        info = getattr(v, "Vk" + kind + "CreateInfo")(**kwargs)
        obj = getattr(v, "vkCreate" + kind)(device, info, None)
        stack.callback(getattr(v, "vkDestroy" + kind), device, obj, None)
        return obj

    buf = v.vkCreateBuffer(device, v.VkBufferCreateInfo(size=size, usage=v.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,
                           sharingMode=v.VK_SHARING_MODE_EXCLUSIVE), None)
    req = v.vkGetBufferMemoryRequirements(device, buf)
    props = v.vkGetPhysicalDeviceMemoryProperties(physical)
    flags = v.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | v.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
    index = next(i for i in range(props.memoryTypeCount) if req.memoryTypeBits & (1 << i)
                 and props.memoryTypes[i].propertyFlags & flags == flags)
    mem = v.vkAllocateMemory(device, v.VkMemoryAllocateInfo(allocationSize=req.size, memoryTypeIndex=index), None)
    stack.callback(v.vkFreeMemory, device, mem, None)
    stack.callback(v.vkDestroyBuffer, device, buf, None)
    v.vkBindBufferMemory(device, buf, mem, 0)
    mapped = v.vkMapMemory(device, mem, 0, size, 0)
    stack.callback(v.vkUnmapMemory, device, mem)
    kind = v.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
    stage = v.VK_SHADER_STAGE_COMPUTE_BIT
    binding = v.VkDescriptorSetLayoutBinding(binding=0, descriptorType=kind, descriptorCount=1, stageFlags=stage)
    layout = create("DescriptorSetLayout", pBindings=[binding])
    pool = create("DescriptorPool", maxSets=1, pPoolSizes=[v.VkDescriptorPoolSize(type=kind, descriptorCount=1)])
    alloc = v.VkDescriptorSetAllocateInfo(descriptorPool=pool, pSetLayouts=[layout])
    descriptors = v.vkAllocateDescriptorSets(device, alloc)[0]
    info = v.VkDescriptorBufferInfo(buffer=buf, offset=0, range=size)
    write = v.VkWriteDescriptorSet(dstSet=descriptors, dstBinding=0, descriptorType=kind, pBufferInfo=[info])
    v.vkUpdateDescriptorSets(device, 1, [write], 0, None)
    module = create("ShaderModule", codeSize=len(code), pCode=code)
    pipeline_layout = create("PipelineLayout", pSetLayouts=[layout])
    cs = v.VkPipelineShaderStageCreateInfo(stage=stage, module=module, pName="main")
    spec = v.VkComputePipelineCreateInfo(stage=cs, layout=pipeline_layout)
    pipeline = v.vkCreateComputePipelines(device, v.VK_NULL_HANDLE, 1, [spec], None)[0]
    stack.callback(v.vkDestroyPipeline, device, pipeline, None)
    command_pool = create("CommandPool", queueFamilyIndex=family)
    commands = v.VkCommandBufferAllocateInfo(commandPool=command_pool,
        level=v.VK_COMMAND_BUFFER_LEVEL_PRIMARY, commandBufferCount=1)
    cmd = v.vkAllocateCommandBuffers(device, commands)[0]
    v.vkBeginCommandBuffer(cmd, v.VkCommandBufferBeginInfo())
    bind = v.VK_PIPELINE_BIND_POINT_COMPUTE
    v.vkCmdBindPipeline(cmd, bind, pipeline)
    v.vkCmdBindDescriptorSets(cmd, bind, pipeline_layout, 0, 1, [descriptors], 0, None)
    v.vkCmdDispatch(cmd, 24, 16, 1)
    barrier = v.VkMemoryBarrier(srcAccessMask=v.VK_ACCESS_SHADER_WRITE_BIT, dstAccessMask=v.VK_ACCESS_HOST_READ_BIT)
    v.vkCmdPipelineBarrier(cmd, v.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, v.VK_PIPELINE_STAGE_HOST_BIT,
                           0, 1, [barrier], 0, None, 0, None)
    v.vkEndCommandBuffer(cmd)
    submit = v.VkSubmitInfo(pCommandBuffers=[cmd])
    fence = create("Fence")
    stack.callback(v.vkDeviceWaitIdle, device)
    timings = []
    for initial, expected, capture in route*20:
        if not timings:
            mapped[:] = initial
        else:
            mapped[:2048] = initial[:2048]
            mapped[512*468*4:] = initial[512*468*4:]
        v.vkResetFences(device, 1, [fence])
        start = time.perf_counter_ns()
        v.vkQueueSubmit(queue, 1, [submit], fence)
        v.vkWaitForFences(device, 1, [fence], True, 5_000_000_000)
        timings.append(time.perf_counter_ns()-start)
        result = bytes(mapped)
        if result != expected:
            raise ValueError("GPU/CPU mismatch at byte %d" % next(
                i for i in range(size) if result[i] != expected[i]))
        if len(timings)<=len(route):
            capture(result)
    print(len(timings), "exact frames, submit-to-fence median ns", statistics.median(timings[1:]),
          "p95 ns", statistics.quantiles(timings[1:],n=100)[94])
