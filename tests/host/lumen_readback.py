# SPDX-License-Identifier: Apache-2.0
"""Offscreen test for the exact LUMEN shader binaries. Requires vulkan and Pillow."""
import contextlib
import gzip
from pathlib import Path
import re
import struct
import statistics
import sys
from PIL import Image
import vulkan as vk


def render(stack, streams):
    instance=vk.vkCreateInstance(vk.VkInstanceCreateInfo(
        pApplicationInfo=vk.VkApplicationInfo(apiVersion=vk.VK_MAKE_VERSION(1,1,0))),None)
    stack.callback(vk.vkDestroyInstance,instance,None)
    gpu,queue_id=next((g,i) for g in vk.vkEnumeratePhysicalDevices(instance)
        for i,f in enumerate(vk.vkGetPhysicalDeviceQueueFamilyProperties(g))
        if f.queueFlags & vk.VK_QUEUE_GRAPHICS_BIT)
    print(vk.vkGetPhysicalDeviceProperties(gpu).deviceName)
    qi=vk.VkDeviceQueueCreateInfo(queueFamilyIndex=queue_id,queueCount=1,pQueuePriorities=[1.])
    d=vk.vkCreateDevice(gpu,vk.VkDeviceCreateInfo(pQueueCreateInfos=[qi]),None)
    stack.callback(vk.vkDestroyDevice,d,None)
    queue=vk.vkGetDeviceQueue(d,queue_id,0)
    mem=vk.vkGetPhysicalDeviceMemoryProperties(gpu)

    def create(kind,**kw):
        info=getattr(vk,"Vk"+kind+"CreateInfo")(**kw)
        obj=getattr(vk,"vkCreate"+kind)(d,info,None)
        stack.callback(getattr(vk,"vkDestroy"+kind),d,obj,None)
        return obj

    def allocation(kind,flags,info):
        obj=getattr(vk,"vkCreate"+kind)(d,info,None)
        req=getattr(vk,"vkGet"+kind+"MemoryRequirements")(d,obj)
        index=next(i for i in range(mem.memoryTypeCount) if req.memoryTypeBits & (1<<i)
                   and mem.memoryTypes[i].propertyFlags & flags == flags)
        m=vk.vkAllocateMemory(d,vk.VkMemoryAllocateInfo(allocationSize=req.size,memoryTypeIndex=index),None)
        stack.callback(vk.vkFreeMemory,d,m,None)
        stack.callback(getattr(vk,"vkDestroy"+kind),d,obj,None)
        getattr(vk,"vkBind"+kind+"Memory")(d,obj,m,0)
        return obj,m

    def buffer(size,usage):
        b,m=allocation("Buffer",vk.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|vk.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
            vk.VkBufferCreateInfo(size=size,usage=usage,sharingMode=0))
        mapped=vk.vkMapMemory(d,m,0,size,0)
        stack.callback(vk.vkUnmapMemory,d,m)
        return b,mapped

    fmt=vk.VK_FORMAT_R8G8B8A8_UNORM
    region=vk.VkImageSubresourceRange(aspectMask=1,levelCount=1,layerCount=1)
    def image(w,h,usage):
        ext=vk.VkExtent3D(width=w,height=h,depth=1)
        img,_=allocation("Image",vk.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT,vk.VkImageCreateInfo(
            imageType=vk.VK_IMAGE_TYPE_2D,format=fmt,extent=ext,mipLevels=1,arrayLayers=1,
            samples=1,tiling=vk.VK_IMAGE_TILING_OPTIMAL,usage=usage,sharingMode=0))
        view=create("ImageView",image=img,viewType=vk.VK_IMAGE_VIEW_TYPE_2D,format=fmt,subresourceRange=region)
        copy=vk.VkBufferImageCopy(imageExtent=ext,imageSubresource=vk.VkImageSubresourceLayers(
            aspectMask=1,layerCount=1))
        return img,view,copy

    pool=create("CommandPool",queueFamilyIndex=queue_id)
    def begin():
        cmd=vk.vkAllocateCommandBuffers(d,vk.VkCommandBufferAllocateInfo(
            commandPool=pool,level=0,commandBufferCount=1))[0]
        vk.vkBeginCommandBuffer(cmd,vk.VkCommandBufferBeginInfo())
        return cmd
    def end(cmd):
        vk.vkEndCommandBuffer(cmd)
        vk.vkQueueSubmit(queue,1,[vk.VkSubmitInfo(pCommandBuffers=[cmd])],vk.VK_NULL_HANDLE)
        vk.vkQueueWaitIdle(queue)

    def barrier(cmd,img,old,new,src,dst):
        b=vk.VkImageMemoryBarrier(srcAccessMask=src,dstAccessMask=dst,oldLayout=old,newLayout=new,
            srcQueueFamilyIndex=vk.VK_QUEUE_FAMILY_IGNORED,dstQueueFamilyIndex=vk.VK_QUEUE_FAMILY_IGNORED,
            image=img,subresourceRange=region)
        vk.vkCmdPipelineBarrier(cmd,vk.VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
            vk.VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,0,None,0,None,1,[b])

    sampler=create("Sampler",magFilter=0,minFilter=0,addressModeU=2,addressModeV=2,addressModeW=2)
    linear=create("Sampler",magFilter=1,minFilter=1,addressModeU=2,addressModeV=2,addressModeW=2)
    images=[]
    root=Path("app/src/main/assets/prisma")
    cmd=begin()
    for name in ("terrain","surveyor","ui","scene"):
        if name=="ui":
            w=h=256
            font=raw=next(streams[0].parent.glob("instances*.font")).read_bytes()
        elif name=="scene":
            w=h=512
            art=raw=gzip.decompress((root/"lanternfen.rgba.gz").read_bytes())
        else:
            png=Image.open(root/(name+"_atlas.png")).convert("RGBA")
            w,h=png.size
            raw=png.tobytes()
        assert len(raw)==w*h*4
        buf,data=buffer(len(raw),vk.VK_BUFFER_USAGE_TRANSFER_SRC_BIT)
        data[:]=raw
        img,view,copy=image(w,h,vk.VK_IMAGE_USAGE_TRANSFER_DST_BIT|vk.VK_IMAGE_USAGE_SAMPLED_BIT)
        dst=vk.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL
        shader=vk.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
        barrier(cmd,img,0,dst,0,vk.VK_ACCESS_TRANSFER_WRITE_BIT)
        vk.vkCmdCopyBufferToImage(cmd,buf,img,dst,1,[copy])
        barrier(cmd,img,dst,shader,vk.VK_ACCESS_TRANSFER_WRITE_BIT,vk.VK_ACCESS_SHADER_READ_BIT)
        images.append(vk.VkDescriptorImageInfo(sampler=linear if name=="ui" else sampler,imageView=view,imageLayout=shader))
    end(cmd)

    kind=vk.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER
    bindings=[vk.VkDescriptorSetLayoutBinding(binding=i,descriptorType=kind,
              descriptorCount=1,stageFlags=vk.VK_SHADER_STAGE_FRAGMENT_BIT) for i in range(4)]
    desc=create("DescriptorSetLayout",pBindings=bindings)
    dp=create("DescriptorPool",maxSets=1,pPoolSizes=[vk.VkDescriptorPoolSize(type=kind,descriptorCount=4)])
    ds=vk.vkAllocateDescriptorSets(d,vk.VkDescriptorSetAllocateInfo(descriptorPool=dp,pSetLayouts=[desc]))[0]
    writes=[vk.VkWriteDescriptorSet(dstSet=ds,dstBinding=i,descriptorType=kind,pImageInfo=[info],
            descriptorCount=1) for i,info in enumerate(images)]
    vk.vkUpdateDescriptorSets(d,4,writes,0,None)
    layout=create("PipelineLayout",pSetLayouts=[desc],pPushConstantRanges=[
        vk.VkPushConstantRange(stageFlags=1,offset=0,size=32)])
    attachment=vk.VkAttachmentDescription(format=fmt,samples=1,loadOp=1,storeOp=0,stencilLoadOp=2,
        stencilStoreOp=1,initialLayout=0,finalLayout=vk.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
    sub=vk.VkSubpassDescription(pipelineBindPoint=0,pColorAttachments=[
        vk.VkAttachmentReference(attachment=0,layout=vk.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)])
    rp=create("RenderPass",pAttachments=[attachment],pSubpasses=[sub])
    stages=[]
    for name,flag in (("vert",1),("frag",16)):
        src=Path("app/src/main/cpp/lumen_quad_"+name+"_spv.hpp").read_text()
        binary=b"".join(struct.pack("<I",int(v,16)) for v in re.findall(r"0x([0-9a-fA-F]{8})u",src))
        mod=create("ShaderModule",codeSize=len(binary),pCode=binary)
        stages.append(vk.VkPipelineShaderStageCreateInfo(stage=flag,module=mod,pName="main"))
    attrs=[vk.VkVertexInputAttributeDescription(location=i,binding=0,offset=i*16,
           format=vk.VK_FORMAT_R32G32B32A32_SFLOAT if i<4 else vk.VK_FORMAT_R32_UINT) for i in range(5)]
    vi=vk.VkPipelineVertexInputStateCreateInfo(pVertexBindingDescriptions=[
        vk.VkVertexInputBindingDescription(binding=0,stride=68,inputRate=1)],pVertexAttributeDescriptions=attrs)
    blend=vk.VkPipelineColorBlendAttachmentState(blendEnable=1,srcColorBlendFactor=6,dstColorBlendFactor=7,
        srcAlphaBlendFactor=1,dstAlphaBlendFactor=7,colorWriteMask=15)
    spec=vk.VkGraphicsPipelineCreateInfo(pStages=stages,pVertexInputState=vi,
        pInputAssemblyState=vk.VkPipelineInputAssemblyStateCreateInfo(topology=3),
        pViewportState=vk.VkPipelineViewportStateCreateInfo(viewportCount=1,scissorCount=1),
        pRasterizationState=vk.VkPipelineRasterizationStateCreateInfo(polygonMode=0,cullMode=0,lineWidth=1.),
        pMultisampleState=vk.VkPipelineMultisampleStateCreateInfo(rasterizationSamples=1),
        pColorBlendState=vk.VkPipelineColorBlendStateCreateInfo(pAttachments=[blend]),
        pDynamicState=vk.VkPipelineDynamicStateCreateInfo(pDynamicStates=[0,1]),layout=layout,renderPass=rp)
    pipeline=vk.vkCreateGraphicsPipelines(d,vk.VK_NULL_HANDLE,1,[spec],None)[0]
    stack.callback(vk.vkDestroyPipeline,d,pipeline,None)
    bits=vk.vkGetPhysicalDeviceQueueFamilyProperties(gpu)[queue_id].timestampValidBits
    period=vk.vkGetPhysicalDeviceProperties(gpu).limits.timestampPeriod
    queries=create("QueryPool",queryType=vk.VK_QUERY_TYPE_TIMESTAMP,queryCount=2) if bits else None
    for path in streams:
        w,h=struct.unpack_from("<ii",path.read_bytes(),20)
        assert 0<w<=4096 and 0<h<=4096
        raw=Path(str(path)+".quads").read_bytes()
        assert raw and len(raw)%68==0
        vb,vertices=buffer(len(raw),vk.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT)
        vertices[:]=raw
        rb,out=buffer(w*h*4,vk.VK_BUFFER_USAGE_TRANSFER_DST_BIT)
        img,view,copy=image(w,h,vk.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT|vk.VK_IMAGE_USAGE_TRANSFER_SRC_BIT)
        fb=create("Framebuffer",renderPass=rp,pAttachments=[view],width=w,height=h,layers=1)
        cmd=begin()
        if queries:
            vk.vkCmdResetQueryPool(cmd,queries,0,2)
            vk.vkCmdWriteTimestamp(cmd,vk.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,queries,0)
        area=vk.VkRect2D(offset=vk.VkOffset2D(x=0,y=0),extent=vk.VkExtent2D(width=w,height=h))
        clear=vk.VkClearValue(color=vk.VkClearColorValue(float32=[0.,0.,0.,1.]))
        vk.vkCmdBeginRenderPass(cmd,vk.VkRenderPassBeginInfo(renderPass=rp,framebuffer=fb,renderArea=area,
            pClearValues=[clear]),0)
        vk.vkCmdSetViewport(cmd,0,1,[vk.VkViewport(x=0,y=0,width=w,height=h,minDepth=0,maxDepth=1)])
        vk.vkCmdSetScissor(cmd,0,1,[area])
        vk.vkCmdBindPipeline(cmd,0,pipeline)
        vk.vkCmdBindDescriptorSets(cmd,0,layout,0,1,[ds],0,None)
        vk.vkCmdBindVertexBuffers(cmd,0,1,[vb],[0])
        push=vk.ffi.new("float[]",[w,h,0,0,1,0,0,1])
        vk.vkCmdPushConstants(cmd,layout,1,0,32,push)
        vk.vkCmdDraw(cmd,6,len(raw)//68,0,0)
        vk.vkCmdEndRenderPass(cmd)
        if queries:
            vk.vkCmdWriteTimestamp(cmd,vk.VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,queries,1)
        src=vk.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL
        barrier(cmd,img,vk.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,src,
                vk.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,vk.VK_ACCESS_TRANSFER_READ_BIT)
        vk.vkCmdCopyImageToBuffer(cmd,img,src,rb,1,[copy])
        end(cmd)
        timings=[]
        if queries:
            ticks=vk.ffi.new("uint64_t[]",2)
            for _ in range(40):
                vk.vkQueueSubmit(queue,1,[vk.VkSubmitInfo(pCommandBuffers=[cmd])],vk.VK_NULL_HANDLE)
                vk.vkQueueWaitIdle(queue)
                vk.vkGetQueryPoolResults(d,queries,0,2,16,ticks,8,vk.VK_QUERY_RESULT_64_BIT)
                timings.append(((ticks[1]-ticks[0])&((1<<bits)-1))*period/1000)
        print(path.stem,len(raw)//68,"GPU pass median us", statistics.median(timings[10:]) if timings else "unsupported")
        frame=Image.frombytes("RGBA",(w,h),bytes(out))
        frame.save(path.with_suffix(".png"))
        if path.stem=="bindings":
            # A is ASCII 65, index 33, cell (1,2) with a one-texel gutter.
            glyph=Image.frombytes("RGBA",(256,256),font).crop((13,33,23,47)).getchannel("A")
            assert glyph.getextrema()==(0,255)
            assert frame.crop((2,2,12,16)).getchannel("R").tobytes()==glyph.tobytes()
            fall=Image.frombytes("RGBA",(512,512),art).crop((2,300,26,372))
            expected=Image.new("RGB",fall.size)
            expected.paste(fall,mask=fall.getchannel("A"))
            actual=frame.crop((24,2,48,74)).convert("RGB")
            assert max(abs(a-b) for a,b in zip(expected.tobytes(),actual.tobytes()))<=1
            print("NATIVE_FONT_AND_SCENE_BINDINGS_PASS")


if __name__=="__main__":
    streams=sorted(Path(sys.argv[1]).glob("*.stream"))
    assert streams
    with contextlib.ExitStack() as stack:
        render(stack,streams)
