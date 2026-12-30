package com.maidoverdrive.extension;

import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.LittleMaidExtension;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.ExtraMaidBrainManager;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.task.*;

@LittleMaidExtension
public class OverdriveLittleMaidExtension implements ILittleMaid {

    @Override
    public void addMaidTask(TaskManager manager) {
        manager.add(new TaskLumberjack());
        manager.add(new TaskMiner());
        manager.add(new TaskShoveler());
        manager.add(new TaskChef());
        manager.add(new TaskGardener());
        manager.add(new TaskComposter());
    }

    @Override
    public void registerTaskData(TaskDataRegister register) {
        OverdriveTaskDataKeys.registerAll(register);
    }

    @Override
    public void addExtraMaidBrain(ExtraMaidBrainManager manager) {
        manager.addExtraMaidBrain(new OverdriveMaidBrain());
    }
}
